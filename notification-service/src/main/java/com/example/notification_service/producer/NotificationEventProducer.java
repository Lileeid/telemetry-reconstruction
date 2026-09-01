package com.example.notification_service.producer;

import com.example.notification_service.dto.NotificationEvent;
import com.example.notification_service.dto.NotificationSentEvent;
import com.example.notification_service.outbox.OutboxEvent;
import com.example.notification_service.outbox.OutboxEventCreated;
import com.example.notification_service.outbox.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEventProducer {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Value("${app.kafka.topics.notifications-sent}")
    private String notificationsSentTopic;

    public void publishNotificationSent(NotificationSentEvent event) {
        publish(notificationsSentTopic, event);
    }

    private void publish(String topic, NotificationEvent event) {
        String payload = objectMapper.writeValueAsString(event);

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .topic(topic)
                .kafkaKey(event.orderId().toString())
                .eventId(event.eventId())
                .eventType(event.eventType())
                .eventVersion(event.eventVersion())
                .transactionId(event.transactionId())
                .correlationId(event.correlationId())
                .causationId(event.causationId())
                .sourceService(event.sourceService())
                .occurredAt(event.occurredAt().toString())
                .payload(payload)
                .createdAt(Instant.now())
                .build();

        outboxEventRepository.save(outboxEvent);
        applicationEventPublisher.publishEvent(new OutboxEventCreated(outboxEvent));

        log.info("{} event queued for publishing: eventId={}, orderId={}, notificationId={}, topic={}, transactionId={}, correlationId={}, causationId={}",
                event.eventType(), event.eventId(), event.orderId(), event.notificationId(),
                topic, event.transactionId(), event.correlationId(), event.causationId());
    }
}
