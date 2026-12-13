package com.demo.ecommerce.common.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentDto(
        String id,
        String orderId,
        String customerId,
        BigDecimal amount,
        String paymentMethod,
        String status,
        String transactionRef,
        Instant processedAt
) {
}
