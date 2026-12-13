package com.demo.ecommerce.common.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record CreateOrderRequest(
        @NotBlank(message = "Customer ID is required") String customerId,
        @NotEmpty(message = "Order items cannot be empty") @Valid List<StockLineItem> items,
        @NotBlank(message = "Payment method is required") String paymentMethod
) {
}
