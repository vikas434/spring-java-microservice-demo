package com.demo.ecommerce.common.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record PaymentRequest(
        @NotBlank(message = "Order ID is required") String orderId,
        @NotBlank(message = "Customer ID is required") String customerId,
        @NotNull(message = "Amount is required") @DecimalMin(value = "0.01", message = "Amount must be > 0") BigDecimal amount,
        @NotBlank(message = "Payment method is required") String paymentMethod
) {
}
