package com.demo.ecommerce.common.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record ReserveStockRequest(
        @NotBlank(message = "Order ID is required") String orderId,
        @NotEmpty(message = "Items cannot be empty") @Valid List<StockLineItem> items
) {
}
