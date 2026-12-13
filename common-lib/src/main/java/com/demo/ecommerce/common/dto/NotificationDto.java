package com.demo.ecommerce.common.dto;

import java.time.Instant;

public record NotificationDto(
        String id,
        String customerId,
        String recipientEmail,
        String orderId,
        String type,
        String subject,
        String message,
        Instant sentAt
) {
}
