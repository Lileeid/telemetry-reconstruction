package com.example.notification_service.service;

import com.example.notification_service.dto.NotificationSentEvent;
import com.example.notification_service.dto.StockReservedEvent;
import com.example.notification_service.dto.StockReservationStatus;
import com.example.notification_service.exception.NotificationProcessingException;
import com.example.notification_service.mapper.NotificationMapper;
import com.example.notification_service.model.Notification;
import com.example.notification_service.model.NotificationStatus;
import com.example.notification_service.model.NotificationType;
import com.example.notification_service.producer.NotificationEventProducer;
import com.example.notification_service.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final String STOCK_RESERVED_EVENT_TYPE = "StockReserved";

    private final NotificationRepository notificationRepository;
    private final NotificationMapper notificationMapper;
    private final NotificationEventProducer notificationEventProducer;

    @Override
    @Transactional
    public void processStockReserved(StockReservedEvent event) {
        validateEvent(event);

        log.info("StockReserved event received for notification processing: eventId={}, orderId={}, paymentId={}, reservationId={}, productId={}, quantity={}, transactionId={}, correlationId={}, causationId={}",
                event.eventId(), event.orderId(), event.paymentId(), event.reservationId(),
                event.productId(), event.quantity(), event.transactionId(), event.correlationId(), event.causationId());

        if (notificationRepository.existsByReservationId(event.reservationId())) {
            log.warn("Notification already exists, skipping duplicate StockReserved event: orderId={}, paymentId={}, reservationId={}, eventId={}, transactionId={}, correlationId={}",
                    event.orderId(), event.paymentId(), event.reservationId(),
                    event.eventId(), event.transactionId(), event.correlationId());
            return;
        }

        Notification notification = buildNotification(event);
        markAsSent(notification);
        notificationRepository.save(notification);

        NotificationSentEvent sentEvent = buildNotificationSentEvent(notification, event);

        notificationEventProducer.publishNotificationSent(sentEvent);

        log.info("Notification sent: notificationId={}, orderId={}, paymentId={}, reservationId={}, productId={}, transactionId={}, correlationId={}, causationId={}",
                notification.getId(), event.orderId(), event.paymentId(), event.reservationId(),
                event.productId(), event.transactionId(), event.correlationId(), event.eventId());
    }

    private void validateEvent(StockReservedEvent event) {
        if (!STOCK_RESERVED_EVENT_TYPE.equals(event.eventType())) {
            throw new NotificationProcessingException("Unsupported event type: " + event.eventType());
        }

        if (event.status() != StockReservationStatus.RESERVED) {
            throw new NotificationProcessingException("Unsupported stock reservation status: " + event.status());
        }

        if (event.userId() == null || event.userId().isBlank()) {
            throw new NotificationProcessingException("userId is required");
        }

        if (event.productId() == null || event.productId().isBlank()) {
            throw new NotificationProcessingException("productId is required");
        }

        if (event.quantity() == null || event.quantity() <= 0) {
            throw new NotificationProcessingException("quantity must be positive");
        }
    }

    private Notification buildNotification(StockReservedEvent event) {
        Instant now = Instant.now();

        return Notification.builder()
                .id(UUID.randomUUID())
                .orderId(event.orderId())
                .reservationId(event.reservationId())
                .paymentId(event.paymentId())
                .userId(event.userId())
                .productId(event.productId())
                .quantity(event.quantity())
                .type(NotificationType.ORDER_CONFIRMED)
                .status(NotificationStatus.PENDING)
                .message(buildNotificationMessage(event))
                .createdAt(now)
                .build();
    }

    private void markAsSent(Notification notification) {
        notification.setStatus(NotificationStatus.SENT);
        notification.setSentAt(Instant.now());
    }

    private NotificationSentEvent buildNotificationSentEvent(Notification notification, StockReservedEvent event) {
        return notificationMapper.toSentEvent(
                notification,
                UUID.randomUUID(),
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                notification.getSentAt()
        );
    }

    private String buildNotificationMessage(StockReservedEvent event) {
        return String.format(
                "Order %s has been confirmed. Product %s, quantity %d reserved successfully.",
                event.orderId(),
                event.productId(),
                event.quantity()
        );
    }
}
