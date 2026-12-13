package com.demo.ecommerce.common.dto;

import jakarta.validation.constraints.NotBlank;

public record CheckoutCartRequest(
        @NotBlank(message = "Payment method is required") String paymentMethod
) {
}
