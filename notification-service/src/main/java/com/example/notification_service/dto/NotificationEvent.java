package com.example.notification_service.dto;

import java.time.Instant;
import java.util.UUID;

public interface NotificationEvent {
    UUID eventId();
    String eventType();
    Integer eventVersion();
    UUID transactionId();
    UUID correlationId();
    UUID causationId();
    UUID orderId();
    UUID notificationId();
    String sourceService();
    Instant occurredAt();
}
