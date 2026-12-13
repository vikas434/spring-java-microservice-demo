package com.demo.ecommerce.common.dto;

import java.math.BigDecimal;

public record CartItemDto(
        String sku,
        String productName,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal subtotal
) {
}
