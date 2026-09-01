package com.example.notification_service.dto;

import java.time.Instant;
import java.util.UUID;

public record StockReservedEvent(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        UUID transactionId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID paymentId,
        UUID reservationId,
        String userId,
        String productId,
        Integer quantity,
        StockReservationStatus status,
        String sourceService,
        Instant occurredAt
) {
}
