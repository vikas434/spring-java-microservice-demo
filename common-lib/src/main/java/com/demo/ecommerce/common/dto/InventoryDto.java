package com.demo.ecommerce.common.dto;

import java.time.Instant;

public record InventoryDto(
        String sku,
        int availableQuantity,
        int reservedQuantity,
        Instant updatedAt
) {
}
