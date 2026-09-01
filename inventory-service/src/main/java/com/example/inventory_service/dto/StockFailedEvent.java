package com.example.inventory_service.dto;

import com.example.inventory_service.model.StockFailureReason;
import com.example.inventory_service.model.StockReservationStatus;

import java.time.Instant;
import java.util.UUID;

public record StockFailedEvent(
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
        StockFailureReason failureReason,
        String sourceService,
        Instant occurredAt
) implements StockEvent {
}
