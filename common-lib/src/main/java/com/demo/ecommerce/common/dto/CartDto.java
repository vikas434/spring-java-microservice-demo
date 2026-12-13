package com.demo.ecommerce.common.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record CartDto(
        String customerId,
        List<CartItemDto> items,
        BigDecimal totalAmount,
        Instant updatedAt
) {
}
