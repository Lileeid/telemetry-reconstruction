package com.example.inventory_service.dto;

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
        UUID paymentId,
        String userId,
        List<OrderItem> items,
        BigDecimal amount,
        PaymentStatus status,
        String sourceService,
        Instant occurredAt
) {
}
