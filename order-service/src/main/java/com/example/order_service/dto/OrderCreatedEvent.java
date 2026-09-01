package com.example.order_service.dto;

import com.example.order_service.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderCreatedEvent(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        UUID transactionId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        String userId,
        List<OrderItem> items,
        BigDecimal amount,
        OrderStatus status,
        String sourceService,
        Instant occurredAt
) {
}
