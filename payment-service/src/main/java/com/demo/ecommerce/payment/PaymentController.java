package com.demo.ecommerce.payment;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.PaymentDto;
import com.demo.ecommerce.common.dto.PaymentRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final InMemoryPaymentRepository repository;

    public PaymentController(InMemoryPaymentRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public ApiResponse<List<PaymentDto>> listPayments() {
        return ApiResponse.ok(repository.findAll());
    }

    @GetMapping("/{id}")
    public ApiResponse<PaymentDto> getPayment(@PathVariable String id) {
        return ApiResponse.ok(repository.findById(id));
    }

    @GetMapping("/order/{orderId}")
    public ApiResponse<PaymentDto> getByOrder(@PathVariable String orderId) {
        return ApiResponse.ok(repository.findByOrderId(orderId));
    }

    @PostMapping
    public ApiResponse<PaymentDto> processPayment(@Valid @RequestBody PaymentRequest request) {
        PaymentDto result = repository.process(request);
        String msg = "COMPLETED".equals(result.status()) ? "Payment approved" : "Payment declined";
        return ApiResponse.ok(msg, result);
    }

    @PostMapping("/{id}/refund")
    public ApiResponse<PaymentDto> refundPayment(@PathVariable String id) {
        return ApiResponse.ok("Payment refunded", repository.refund(id));
    }
}
