package com.example.payment_service.producer;

import com.example.payment_service.dto.PaymentCompletedEvent;
import com.example.payment_service.dto.PaymentEvent;
import com.example.payment_service.dto.PaymentFailedEvent;
import com.example.payment_service.outbox.OutboxEvent;
import com.example.payment_service.outbox.OutboxEventCreated;
import com.example.payment_service.outbox.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventProducer {

    private static final String PAYMENTS_COMPLETED_TOPIC = "payments.completed";
    private static final String PAYMENTS_FAILED_TOPIC = "payments.failed";

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    public void publishPaymentCompleted(PaymentCompletedEvent event) {
        publish(PAYMENTS_COMPLETED_TOPIC, event);
    }

    public void publishPaymentFailed(PaymentFailedEvent event) {
        publish(PAYMENTS_FAILED_TOPIC, event);
    }

    private void publish(String topic, PaymentEvent event) {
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

        log.info("{} event queued for publishing: eventId={}, paymentId={}, orderId={}, topic={}, correlationId={}",
                event.eventType(), event.eventId(), event.paymentId(), event.orderId(), topic, event.correlationId());
    }
}
