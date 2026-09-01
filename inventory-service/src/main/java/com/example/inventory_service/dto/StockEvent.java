package com.example.inventory_service.dto;

import com.example.inventory_service.model.StockReservationStatus;

import java.time.Instant;
import java.util.UUID;

public interface StockEvent {
    UUID eventId();
    String eventType();
    Integer eventVersion();
    UUID transactionId();
    UUID correlationId();
    UUID causationId();
    UUID orderId();
    UUID reservationId();
    String productId();
    Integer quantity();
    String sourceService();
    Instant occurredAt();
}
