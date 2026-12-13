package com.demo.ecommerce.common.dto;

import java.time.Instant;
import java.util.List;

public record StockReservationDto(
        String reservationId,
        String orderId,
        String status,
        List<StockLineItem> items,
        Instant createdAt
) {
}
