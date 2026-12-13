package com.demo.ecommerce.common.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record CustomerDto(
        String id,
        @NotBlank(message = "Customer name is required") String name,
        @NotBlank(message = "Email is required") @Email(message = "Invalid email format") String email,
        @NotBlank(message = "Shipping address is required") String shippingAddress,
        String tier
) {
}
