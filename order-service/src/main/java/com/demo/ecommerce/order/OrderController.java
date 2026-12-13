package com.demo.ecommerce.order;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.CheckoutCartRequest;
import com.demo.ecommerce.common.dto.CreateOrderRequest;
import com.demo.ecommerce.common.dto.OrderDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderOrchestrationService orderService;

    public OrderController(OrderOrchestrationService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public ApiResponse<List<OrderDto>> listOrders(@RequestParam(required = false) String customerId) {
        return ApiResponse.ok(orderService.listOrders(customerId));
    }

    @GetMapping("/{orderId}")
    public ApiResponse<OrderDto> getOrder(@PathVariable String orderId) {
        return ApiResponse.ok(orderService.getOrder(orderId));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<OrderDto>> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        OrderDto order = orderService.createOrder(request);
        return buildOrderResponse(order);
    }

    @PostMapping("/checkout/{customerId}")
    public ResponseEntity<ApiResponse<OrderDto>> checkoutCart(
            @PathVariable String customerId,
            @Valid @RequestBody CheckoutCartRequest request) {
        OrderDto order = orderService.checkoutCart(customerId, request);
        return buildOrderResponse(order);
    }

    @PostMapping("/{orderId}/cancel")
    public ApiResponse<OrderDto> cancelOrder(@PathVariable String orderId) {
        return ApiResponse.ok("Order cancelled and refunded", orderService.cancelOrder(orderId));
    }

    private ResponseEntity<ApiResponse<OrderDto>> buildOrderResponse(OrderDto order) {
        if ("CONFIRMED".equals(order.status())) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(ApiResponse.ok("Order confirmed", order));
        }
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ApiResponse<>(false, order.failureReason(), order, Instant.now()));
    }
}
