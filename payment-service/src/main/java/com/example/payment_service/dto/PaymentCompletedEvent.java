package com.example.payment_service.dto;

import com.example.payment_service.model.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentCompletedEvent(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        UUID transactionId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        String userId,
        UUID paymentId,
        List<OrderItem> items,
        BigDecimal amount,
        PaymentStatus status,
        String sourceService,
        Instant occurredAt
) implements PaymentEvent {
}
