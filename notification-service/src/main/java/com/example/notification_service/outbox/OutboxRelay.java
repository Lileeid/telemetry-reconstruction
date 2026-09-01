package com.example.notification_service.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private static final String HEADER_EVENT_ID = "event_id";
    private static final String HEADER_EVENT_TYPE = "event_type";
    private static final String HEADER_EVENT_VERSION = "event_version";
    private static final String HEADER_TRANSACTION_ID = "transaction_id";
    private static final String HEADER_CORRELATION_ID = "correlation_id";
    private static final String HEADER_CAUSATION_ID = "causation_id";
    private static final String HEADER_SOURCE_SERVICE = "source_service";
    private static final String HEADER_OCCURRED_AT = "occurred_at";

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onOutboxEventCreated(OutboxEventCreated event) {
        publish(event.outboxEvent());
    }

    @Scheduled(fixedDelay = 300)
    @Transactional
    public void publishPending() {
        List<OutboxEvent> pending = outboxEventRepository.findTop50ByPublishedAtIsNullOrderByCreatedAtAsc();
        for (OutboxEvent outboxEvent : pending) {
            publish(outboxEvent);
        }
    }

    private void publish(OutboxEvent outboxEvent) {
        if (outboxEventRepository.claim(outboxEvent.getId(), Instant.now()) == 0) {
            return;
        }

        try {
            ProducerRecord<String, String> record = buildRecord(outboxEvent);

            kafkaTemplate.send(record).get();

            log.info("Outbox event published: outboxId={}, eventType={}, topic={}, transactionId={}",
                    outboxEvent.getId(), outboxEvent.getEventType(), outboxEvent.getTopic(), outboxEvent.getTransactionId());

        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            outboxEventRepository.unclaim(outboxEvent.getId());

            log.error("Failed to publish outbox event, will retry: outboxId={}, eventType={}, topic={}",
                    outboxEvent.getId(), outboxEvent.getEventType(), outboxEvent.getTopic(), ex);
        }
    }

    private ProducerRecord<String, String> buildRecord(OutboxEvent outboxEvent) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(outboxEvent.getTopic(), outboxEvent.getKafkaKey(), outboxEvent.getPayload());

        addHeader(record, HEADER_EVENT_ID, outboxEvent.getEventId().toString());
        addHeader(record, HEADER_EVENT_TYPE, outboxEvent.getEventType());
        addHeader(record, HEADER_EVENT_VERSION, outboxEvent.getEventVersion().toString());
        addHeader(record, HEADER_TRANSACTION_ID, outboxEvent.getTransactionId().toString());
        addHeader(record, HEADER_CORRELATION_ID, outboxEvent.getCorrelationId().toString());
        if (outboxEvent.getCausationId() != null) {
            addHeader(record, HEADER_CAUSATION_ID, outboxEvent.getCausationId().toString());
        }
        addHeader(record, HEADER_SOURCE_SERVICE, outboxEvent.getSourceService());
        addHeader(record, HEADER_OCCURRED_AT, outboxEvent.getOccurredAt());

        return record;
    }

    private void addHeader(ProducerRecord<String, String> record, String key, String value) {
        record.headers().add(key, value.getBytes(StandardCharsets.UTF_8));
    }
}
