package com.demo.ecommerce.common.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ProductDto(
        @NotBlank(message = "SKU is required") String sku,
        @NotBlank(message = "Product name is required") String name,
        String description,
        @NotBlank(message = "Category is required") String category,
        @NotNull(message = "Price is required") @DecimalMin(value = "0.01", message = "Price must be > 0") BigDecimal price,
        boolean active
) {
}
