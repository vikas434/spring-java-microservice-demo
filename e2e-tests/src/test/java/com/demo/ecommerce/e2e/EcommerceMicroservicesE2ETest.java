package com.demo.ecommerce.e2e;

import com.demo.ecommerce.cart.CartServiceApplication;
import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.*;
import com.demo.ecommerce.customer.CustomerServiceApplication;
import com.demo.ecommerce.gateway.ApiGatewayApplication;
import com.demo.ecommerce.inventory.InventoryServiceApplication;
import com.demo.ecommerce.notification.NotificationServiceApplication;
import com.demo.ecommerce.order.OrderServiceApplication;
import com.demo.ecommerce.payment.PaymentServiceApplication;
import com.demo.ecommerce.product.ProductServiceApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EcommerceMicroservicesE2ETest {

    private static final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    private static RestClient gateway;

    @BeforeAll
    static void bootEntireMicroserviceMesh() {
        String productUrl = startService(ProductServiceApplication.class);
        String inventoryUrl = startService(InventoryServiceApplication.class);
        String customerUrl = startService(CustomerServiceApplication.class);
        String paymentUrl = startService(PaymentServiceApplication.class);
        String notificationUrl = startService(NotificationServiceApplication.class);

        String cartUrl = startService(CartServiceApplication.class,
                "--services.product.url=" + productUrl);

        String orderUrl = startService(OrderServiceApplication.class,
                "--services.product.url=" + productUrl,
                "--services.inventory.url=" + inventoryUrl,
                "--services.customer.url=" + customerUrl,
                "--services.cart.url=" + cartUrl,
                "--services.payment.url=" + paymentUrl,
                "--services.notification.url=" + notificationUrl);

        String gatewayUrl = startService(ApiGatewayApplication.class,
                "--services.product.url=" + productUrl,
                "--services.inventory.url=" + inventoryUrl,
                "--services.customer.url=" + customerUrl,
                "--services.cart.url=" + cartUrl,
                "--services.order.url=" + orderUrl,
                "--services.payment.url=" + paymentUrl,
                "--services.notification.url=" + notificationUrl);

        gateway = RestClient.builder().baseUrl(gatewayUrl).build();
    }

    @AfterAll
    static void stopAllServices() {
        List<ConfigurableApplicationContext> reverse = new ArrayList<>(contexts);
        Collections.reverse(reverse);
        for (ConfigurableApplicationContext ctx : reverse) {
            try {
                ctx.close();
            } catch (Exception ignored) {
            }
        }
        contexts.clear();
    }

    private static String startService(Class<?> appClass, String... extraArgs) {
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--spring.jmx.enabled=false");
        args.add("--spring.main.banner-mode=off");
        Collections.addAll(args, extraArgs);

        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(appClass)
                .run(args.toArray(String[]::new));
        contexts.add(ctx);
        int port = ((WebServerApplicationContext) ctx).getWebServer().getPort();
        return "http://localhost:" + port;
    }

    @Test
    void fullEcommerceLifecycleThroughApiGateway() {
        // 1. Verify aggregated mesh health through API Gateway
        ApiResponse<Map<String, Object>> health = gateway.get()
                .uri("/api/gateway/health")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(health).isNotNull();
        assertThat(health.data().get("allServicesHealthy")).isEqualTo(true);

        // 2. Browse seeded HashMap catalog & initial stock
        ApiResponse<List<ProductDto>> catalog = gateway.get()
                .uri("/api/products")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(catalog.data()).hasSize(5);

        InventoryDto initialKeyboardStock = getStock("SKU-KEYBD-02");
        assertThat(initialKeyboardStock.availableQuantity()).isEqualTo(40);

        // 3. Add 2 keyboards ($119.50 each) + 1 mouse ($69.00) to CUST-1001's cart => $308.00
        gateway.post()
                .uri("/api/carts/CUST-1001/items")
                .body(new AddCartItemRequest("SKU-KEYBD-02", 2))
                .retrieve()
                .toBodilessEntity();

        ApiResponse<CartDto> cartAfterAdds = gateway.post()
                .uri("/api/carts/CUST-1001/items")
                .body(new AddCartItemRequest("SKU-MOUSE-03", 1))
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(cartAfterAdds.data().items()).hasSize(2);
        assertThat(cartAfterAdds.data().totalAmount()).isEqualByComparingTo(new BigDecimal("308.00"));

        // 4. Simulate DECLINED_CARD checkout -> verify Saga rollback restores stock and keeps cart intact
        ResponseEntity<ApiResponse<OrderDto>> failedCheckout = gateway.post()
                .uri("/api/orders/checkout/CUST-1001")
                .body(new CheckoutCartRequest("DECLINED_CARD"))
                .retrieve()
                .onStatus(HttpStatusCode::isError, (req, res) -> {})
                .toEntity(new ParameterizedTypeReference<>() {});
        assertThat(failedCheckout.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(failedCheckout.getBody().data().status()).isEqualTo("PAYMENT_FAILED");

        InventoryDto stockAfterRollback = getStock("SKU-KEYBD-02");
        assertThat(stockAfterRollback.availableQuantity()).isEqualTo(40);
        assertThat(stockAfterRollback.reservedQuantity()).isZero();

        ApiResponse<CartDto> cartStillPresent = gateway.get()
                .uri("/api/carts/CUST-1001")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(cartStillPresent.data().items()).hasSize(2);

        // 5. Retry checkout with valid CREDIT_CARD -> verify CONFIRMED, stock deducted, cart cleared, notification sent
        ResponseEntity<ApiResponse<OrderDto>> okCheckout = gateway.post()
                .uri("/api/orders/checkout/CUST-1001")
                .body(new CheckoutCartRequest("CREDIT_CARD"))
                .retrieve()
                .toEntity(new ParameterizedTypeReference<>() {});
        assertThat(okCheckout.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        OrderDto confirmedOrder = okCheckout.getBody().data();
        assertThat(confirmedOrder.status()).isEqualTo("CONFIRMED");
        assertThat(confirmedOrder.totalAmount()).isEqualByComparingTo(new BigDecimal("308.00"));

        assertThat(getStock("SKU-KEYBD-02").availableQuantity()).isEqualTo(38);
        assertThat(getStock("SKU-MOUSE-03").availableQuantity()).isEqualTo(59);

        ApiResponse<CartDto> clearedCart = gateway.get()
                .uri("/api/carts/CUST-1001")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(clearedCart.data().items()).isEmpty();

        // 6. Cancel the confirmed order -> verify payment refunded, stock restored, notification logged
        ApiResponse<OrderDto> cancelled = gateway.post()
                .uri("/api/orders/{id}/cancel", confirmedOrder.id())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(cancelled.data().status()).isEqualTo("CANCELLED");

        assertThat(getStock("SKU-KEYBD-02").availableQuantity()).isEqualTo(40);
        assertThat(getStock("SKU-MOUSE-03").availableQuantity()).isEqualTo(60);

        ApiResponse<PaymentDto> paymentAfterCancel = gateway.get()
                .uri("/api/payments/{id}", confirmedOrder.paymentId())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(paymentAfterCancel.data().status()).isEqualTo("REFUNDED");

        ApiResponse<List<NotificationDto>> notifications = gateway.get()
                .uri("/api/notifications?customerId=CUST-1001")
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        assertThat(notifications.data())
                .extracting(NotificationDto::type)
                .contains("PAYMENT_FAILED", "ORDER_CONFIRMED", "ORDER_CANCELLED");
    }

    private InventoryDto getStock(String sku) {
        ApiResponse<InventoryDto> res = gateway.get()
                .uri("/api/inventory/{sku}", sku)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});
        return res.data();
    }
}
