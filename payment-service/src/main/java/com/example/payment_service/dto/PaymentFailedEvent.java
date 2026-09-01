package com.example.payment_service.dto;

import com.example.payment_service.model.PaymentFailureReason;
import com.example.payment_service.model.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentFailedEvent(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        UUID transactionId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID paymentId,
        BigDecimal amount,
        PaymentStatus status,
        PaymentFailureReason failureReason,
        String sourceService,
        Instant occurredAt
) implements PaymentEvent {
}
