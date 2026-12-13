package com.demo.ecommerce.order;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.*;
import com.demo.ecommerce.common.exception.BusinessRuleException;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import com.demo.ecommerce.common.exception.UpstreamServiceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class OrderOrchestrationService {

    private static final Logger log = LoggerFactory.getLogger(OrderOrchestrationService.class);

    private final Map<String, OrderDto> ordersById = new ConcurrentHashMap<>();

    private final RestClient productClient;
    private final RestClient inventoryClient;
    private final RestClient customerClient;
    private final RestClient cartClient;
    private final RestClient paymentClient;
    private final RestClient notificationClient;

    public OrderOrchestrationService(
            RestClient.Builder builder,
            @Value("${services.product.url:http://localhost:8081}") String productUrl,
            @Value("${services.inventory.url:http://localhost:8082}") String inventoryUrl,
            @Value("${services.customer.url:http://localhost:8083}") String customerUrl,
            @Value("${services.cart.url:http://localhost:8084}") String cartUrl,
            @Value("${services.payment.url:http://localhost:8086}") String paymentUrl,
            @Value("${services.notification.url:http://localhost:8087}") String notificationUrl) {
        this.productClient = builder.clone().baseUrl(productUrl).build();
        this.inventoryClient = builder.clone().baseUrl(inventoryUrl).build();
        this.customerClient = builder.clone().baseUrl(customerUrl).build();
        this.cartClient = builder.clone().baseUrl(cartUrl).build();
        this.paymentClient = builder.clone().baseUrl(paymentUrl).build();
        this.notificationClient = builder.clone().baseUrl(notificationUrl).build();
    }

    public List<OrderDto> listOrders(String customerId) {
        return ordersById.values().stream()
                .filter(o -> customerId == null || customerId.isBlank() || customerId.equals(o.customerId()))
                .sorted(Comparator.comparing(OrderDto::createdAt).reversed())
                .toList();
    }

    public OrderDto getOrder(String orderId) {
        OrderDto order = ordersById.get(orderId);
        if (order == null) {
            throw new ResourceNotFoundException("Order not found: " + orderId);
        }
        return order;
    }

    public OrderDto checkoutCart(String customerId, CheckoutCartRequest request) {
        CartDto cart = unwrap(cartClient.get()
                        .uri("/api/carts/{customerId}", customerId)
                        .retrieve()
                        .onStatus(HttpStatusCode::isError, (req, res) -> {
                            throw new UpstreamServiceException("Failed to fetch cart for " + customerId);
                        })
                        .body(new ParameterizedTypeReference<ApiResponse<CartDto>>() {}),
                "cart-service");

        if (cart.items() == null || cart.items().isEmpty()) {
            throw new BusinessRuleException("Cart is empty for customer: " + customerId);
        }

        List<StockLineItem> lineItems = cart.items().stream()
                .map(i -> new StockLineItem(i.sku(), i.quantity()))
                .toList();

        OrderDto placed = createOrder(new CreateOrderRequest(customerId, lineItems, request.paymentMethod()));
        if ("CONFIRMED".equals(placed.status())) {
            try {
                cartClient.delete()
                        .uri("/api/carts/{customerId}", customerId)
                        .retrieve()
                        .toBodilessEntity();
            } catch (RestClientException ex) {
                log.warn("Non-fatal: failed to clear cart for customer {}: {}", customerId, ex.getMessage());
            }
        }
        return placed;
    }

    public OrderDto createOrder(CreateOrderRequest request) {
        CustomerDto customer = fetchCustomer(request.customerId());
        List<StockLineItem> normalizedLines = normalizeItems(request.items());

        List<OrderItemDto> orderItems = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (StockLineItem line : normalizedLines) {
            ProductDto product = fetchProduct(line.sku());
            if (!product.active()) {
                throw new BusinessRuleException("Product is not active: " + product.sku());
            }
            BigDecimal subtotal = product.price().multiply(BigDecimal.valueOf(line.quantity()));
            orderItems.add(new OrderItemDto(
                    product.sku(), product.name(), product.price(), line.quantity(), subtotal));
            totalAmount = totalAmount.add(subtotal);
        }

        String orderId = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        StockReservationDto reservation = reserveStock(orderId, normalizedLines);

        PaymentDto payment = processPayment(new PaymentRequest(
                orderId, customer.id(), totalAmount, request.paymentMethod()));

        Instant now = Instant.now();
        if (!"COMPLETED".equals(payment.status())) {
            releaseStockSafely(reservation.reservationId());
            String reason = "Payment declined (" + payment.transactionRef() + "); reserved stock rolled back";
            OrderDto failedOrder = new OrderDto(
                    orderId,
                    customer.id(),
                    customer.name(),
                    customer.shippingAddress(),
                    List.copyOf(orderItems),
                    totalAmount,
                    "PAYMENT_FAILED",
                    payment.id(),
                    reservation.reservationId(),
                    reason,
                    now);
            ordersById.put(orderId, failedOrder);
            sendNotificationSafely(new NotificationRequest(
                    customer.id(),
                    customer.email(),
                    orderId,
                    "PAYMENT_FAILED",
                    "Payment failed for order " + orderId,
                    "Your order of $" + totalAmount + " could not be charged. Reserved inventory was released."));
            return failedOrder;
        }

        confirmStock(reservation.reservationId());

        OrderDto confirmedOrder = new OrderDto(
                orderId,
                customer.id(),
                customer.name(),
                customer.shippingAddress(),
                List.copyOf(orderItems),
                totalAmount,
                "CONFIRMED",
                payment.id(),
                reservation.reservationId(),
                null,
                now);
        ordersById.put(orderId, confirmedOrder);

        sendNotificationSafely(new NotificationRequest(
                customer.id(),
                customer.email(),
                orderId,
                "ORDER_CONFIRMED",
                "Order Confirmed: " + orderId,
                "Hi " + customer.name() + ", your order " + orderId + " for $" + totalAmount
                        + " is confirmed and shipping to " + customer.shippingAddress() + "."));

        return confirmedOrder;
    }

    public synchronized OrderDto cancelOrder(String orderId) {
        OrderDto existing = getOrder(orderId);
        if ("CANCELLED".equals(existing.status())) {
            return existing;
        }
        if (!"CONFIRMED".equals(existing.status())) {
            throw new BusinessRuleException("Only CONFIRMED orders can be cancelled; current=" + existing.status());
        }

        CustomerDto customer = fetchCustomer(existing.customerId());
        refundPayment(existing.paymentId());
        releaseStockSafely(existing.reservationId());

        OrderDto cancelled = new OrderDto(
                existing.id(),
                existing.customerId(),
                existing.customerName(),
                existing.shippingAddress(),
                existing.items(),
                existing.totalAmount(),
                "CANCELLED",
                existing.paymentId(),
                existing.reservationId(),
                "Cancelled by customer; payment refunded and stock restored",
                existing.createdAt());
        ordersById.put(orderId, cancelled);

        sendNotificationSafely(new NotificationRequest(
                customer.id(),
                customer.email(),
                orderId,
                "ORDER_CANCELLED",
                "Order Cancelled & Refunded: " + orderId,
                "Order " + orderId + " has been cancelled and $" + existing.totalAmount() + " was refunded."));
        return cancelled;
    }

    private List<StockLineItem> normalizeItems(List<StockLineItem> items) {
        Map<String, Integer> merged = new LinkedHashMap<>();
        for (StockLineItem item : items) {
            merged.merge(item.sku().trim(), item.quantity(), Integer::sum);
        }
        return merged.entrySet().stream()
                .map(e -> new StockLineItem(e.getKey(), e.getValue()))
                .toList();
    }

    private CustomerDto fetchCustomer(String customerId) {
        try {
            ApiResponse<CustomerDto> res = customerClient.get()
                    .uri("/api/customers/{id}", customerId)
                    .retrieve()
                    .onStatus(s -> s.value() == 404, (req, resp) -> {
                        throw new ResourceNotFoundException("Customer not found: " + customerId);
                    })
                    .onStatus(HttpStatusCode::isError, (req, resp) -> {
                        throw new UpstreamServiceException("customer-service error: " + resp.getStatusCode());
                    })
                    .body(new ParameterizedTypeReference<>() {});
            return unwrap(res, "customer-service");
        } catch (ResourceNotFoundException | UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Cannot reach customer-service: " + ex.getMessage(), ex);
        }
    }

    private ProductDto fetchProduct(String sku) {
        try {
            ApiResponse<ProductDto> res = productClient.get()
                    .uri("/api/products/{sku}", sku)
                    .retrieve()
                    .onStatus(s -> s.value() == 404, (req, resp) -> {
                        throw new ResourceNotFoundException("Product not found: " + sku);
                    })
                    .onStatus(HttpStatusCode::isError, (req, resp) -> {
                        throw new UpstreamServiceException("product-service error: " + resp.getStatusCode());
                    })
                    .body(new ParameterizedTypeReference<>() {});
            return unwrap(res, "product-service");
        } catch (ResourceNotFoundException | UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Cannot reach product-service: " + ex.getMessage(), ex);
        }
    }

    private StockReservationDto reserveStock(String orderId, List<StockLineItem> items) {
        try {
            ApiResponse<StockReservationDto> res = inventoryClient.post()
                    .uri("/api/inventory/reserve")
                    .body(new ReserveStockRequest(orderId, items))
                    .retrieve()
                    .onStatus(s -> s.value() == 409 || s.value() == 404, (req, resp) -> {
                        throw new BusinessRuleException("Insufficient inventory to fulfill order " + orderId);
                    })
                    .onStatus(HttpStatusCode::isError, (req, resp) -> {
                        throw new UpstreamServiceException("inventory-service error: " + resp.getStatusCode());
                    })
                    .body(new ParameterizedTypeReference<>() {});
            return unwrap(res, "inventory-service");
        } catch (BusinessRuleException | UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Cannot reach inventory-service: " + ex.getMessage(), ex);
        }
    }

    private void confirmStock(String reservationId) {
        try {
            inventoryClient.post()
                    .uri("/api/inventory/confirm/{id}", reservationId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Failed confirming inventory reservation " + reservationId, ex);
        }
    }

    private void releaseStockSafely(String reservationId) {
        try {
            inventoryClient.post()
                    .uri("/api/inventory/release/{id}", reservationId)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.error("Failed releasing reservation {}: {}", reservationId, ex.getMessage());
        }
    }

    private PaymentDto processPayment(PaymentRequest paymentRequest) {
        try {
            ApiResponse<PaymentDto> res = paymentClient.post()
                    .uri("/api/payments")
                    .body(paymentRequest)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, resp) -> {
                        throw new UpstreamServiceException("payment-service error: " + resp.getStatusCode());
                    })
                    .body(new ParameterizedTypeReference<>() {});
            return unwrap(res, "payment-service");
        } catch (UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Cannot reach payment-service: " + ex.getMessage(), ex);
        }
    }

    private void refundPayment(String paymentId) {
        try {
            paymentClient.post()
                    .uri("/api/payments/{id}/refund", paymentId)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, resp) -> {
                        throw new UpstreamServiceException("Refund failed in payment-service: " + resp.getStatusCode());
                    })
                    .toBodilessEntity();
        } catch (UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Cannot reach payment-service for refund", ex);
        }
    }

    private void sendNotificationSafely(NotificationRequest request) {
        try {
            notificationClient.post()
                    .uri("/api/notifications")
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            log.warn("Non-fatal: notification-service unreachable: {}", ex.getMessage());
        }
    }

    private <T> T unwrap(ApiResponse<T> response, String serviceName) {
        if (response == null || response.data() == null) {
            throw new UpstreamServiceException("Empty payload from " + serviceName);
        }
        return response.data();
    }
}
