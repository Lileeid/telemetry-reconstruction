package com.example.notification_service.mapper;

import com.example.notification_service.dto.NotificationResponse;
import com.example.notification_service.dto.NotificationSentEvent;
import com.example.notification_service.model.Notification;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.UUID;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface NotificationMapper {

    @Mapping(target = "id", source = "notification.id")
    @Mapping(target = "orderId", source = "notification.orderId")
    @Mapping(target = "paymentId", source = "notification.paymentId")
    @Mapping(target = "reservationId", source = "notification.reservationId")
    @Mapping(target = "userId", source = "notification.userId")
    @Mapping(target = "productId", source = "notification.productId")
    @Mapping(target = "quantity", source = "notification.quantity")
    @Mapping(target = "type", source = "notification.type")
    @Mapping(target = "status", source = "notification.status")
    @Mapping(target = "failureReason", source = "notification.failureReason")
    @Mapping(target = "message", source = "notification.message")
    @Mapping(target = "createdAt", source = "notification.createdAt")
    @Mapping(target = "sentAt", source = "notification.sentAt")
    NotificationResponse toResponse(Notification notification);

    @Mapping(target = "eventType", constant = "NotificationSent")
    @Mapping(target = "eventVersion", constant = "1")
    @Mapping(target = "eventId", source = "eventId")
    @Mapping(target = "transactionId", source = "transactionId")
    @Mapping(target = "correlationId", source = "correlationId")
    @Mapping(target = "causationId", source = "causationId")
    @Mapping(target = "notificationId", source = "notification.id")
    @Mapping(target = "orderId", source = "notification.orderId")
    @Mapping(target = "paymentId", source = "notification.paymentId")
    @Mapping(target = "reservationId", source = "notification.reservationId")
    @Mapping(target = "userId", source = "notification.userId")
    @Mapping(target = "productId", source = "notification.productId")
    @Mapping(target = "quantity", source = "notification.quantity")
    @Mapping(target = "type", source = "notification.type")
    @Mapping(target = "status", source = "notification.status")
    @Mapping(target = "message", source = "notification.message")
    @Mapping(target = "sourceService", constant = "notification-service")
    @Mapping(target = "occurredAt", source = "occurredAt")
    NotificationSentEvent toSentEvent(
            Notification notification,
            UUID eventId,
            UUID transactionId,
            UUID correlationId,
            UUID causationId,
            Instant occurredAt
    );
}
