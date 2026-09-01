package com.example.notification_service.dto;

import com.example.notification_service.model.NotificationFailureReason;
import com.example.notification_service.model.NotificationStatus;
import com.example.notification_service.model.NotificationType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationResponse {

    private UUID id;
    private UUID orderId;
    private UUID paymentId;
    private UUID reservationId;
    private String userId;
    private String productId;
    private Integer quantity;
    private NotificationType type;
    private NotificationStatus status;
    private NotificationFailureReason failureReason;
    private String message;
    private Instant createdAt;
    private Instant sentAt;
}
