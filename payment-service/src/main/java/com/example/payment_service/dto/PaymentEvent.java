package com.example.payment_service.dto;

import java.time.Instant;
import java.util.UUID;

public interface PaymentEvent {

    UUID eventId();

    String eventType();

    Integer eventVersion();

    UUID transactionId();

    UUID correlationId();

    UUID causationId();

    UUID orderId();

    UUID paymentId();

    String sourceService();

    Instant occurredAt();
}