package com.example.notification_service.dto;

import com.example.notification_service.model.NotificationStatus;
import com.example.notification_service.model.NotificationType;

import java.time.Instant;
import java.util.UUID;

public record NotificationSentEvent(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        UUID transactionId,
        UUID correlationId,
        UUID causationId,
        UUID orderId,
        UUID paymentId,
        UUID reservationId,
        UUID notificationId,
        String userId,
        String productId,
        Integer quantity,
        NotificationType type,
        NotificationStatus status,
        String message,
        String sourceService,
        Instant occurredAt
) implements NotificationEvent {
}
