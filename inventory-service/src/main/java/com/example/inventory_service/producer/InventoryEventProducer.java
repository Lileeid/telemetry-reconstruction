package com.example.inventory_service.producer;

import com.example.inventory_service.dto.StockEvent;
import com.example.inventory_service.dto.StockFailedEvent;
import com.example.inventory_service.dto.StockReservedEvent;
import com.example.inventory_service.outbox.OutboxEvent;
import com.example.inventory_service.outbox.OutboxEventCreated;
import com.example.inventory_service.outbox.OutboxEventRepository;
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
public class InventoryEventProducer {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Value("${app.kafka.topics.stock-reserved}")
    private String stockReservedTopic;

    @Value("${app.kafka.topics.stock-failed}")
    private String stockFailedTopic;

    public void publishStockReserved(StockReservedEvent event) {
        publish(stockReservedTopic, event);
    }

    public void publishStockFailed(StockFailedEvent event) {
        publish(stockFailedTopic, event);
    }

    private void publish(String topic, StockEvent event) {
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

        log.info("{} event queued for publishing: eventId={}, orderId={}, reservationId={}, topic={}, transactionId={}, correlationId={}, causationId={}",
                event.eventType(), event.eventId(), event.orderId(), event.reservationId(),
                topic, event.transactionId(), event.correlationId(), event.causationId());
    }
}
