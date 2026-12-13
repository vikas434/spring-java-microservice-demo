package com.demo.ecommerce.common.dto;

import jakarta.validation.constraints.NotBlank;

public record NotificationRequest(
        @NotBlank(message = "Customer ID is required") String customerId,
        String recipientEmail,
        String orderId,
        @NotBlank(message = "Notification type is required") String type,
        @NotBlank(message = "Subject is required") String subject,
        @NotBlank(message = "Message is required") String message
) {
}
