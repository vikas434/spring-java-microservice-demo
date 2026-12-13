package com.demo.ecommerce.common.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderDto(
        String id,
        String customerId,
        String customerName,
        String shippingAddress,
        List<OrderItemDto> items,
        BigDecimal totalAmount,
        String status,
        String paymentId,
        String reservationId,
        String failureReason,
        Instant createdAt
) {
}
