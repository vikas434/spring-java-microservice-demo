package com.demo.ecommerce.common.dto;

import java.math.BigDecimal;

public record OrderItemDto(
        String sku,
        String productName,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal
) {
}
