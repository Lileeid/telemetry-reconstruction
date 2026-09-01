package com.example.correlationengine.collect;

import com.example.correlationengine.model.ObservedEvent;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

public final class TelemetryCollector {

    private static final List<String> BUSINESS_TOPICS = List.of(
            "orders.created",
            "payments.completed",
            "payments.failed",
            "stock.reserved",
            "stock.failed",
            "notifications.sent"
    );

    private final String bootstrapServers;

    public TelemetryCollector(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public List<ObservedEvent> collect(Duration idleTimeout, Duration maxWait) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "correlation-engine-" + UUID.randomUUID());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");

        List<ObservedEvent> events = new ArrayList<>();
        long deadline = System.currentTimeMillis() + maxWait.toMillis();

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(BUSINESS_TOPICS);

            long lastRecordAt = System.currentTimeMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) {
                    lastRecordAt = System.currentTimeMillis();
                    for (ConsumerRecord<String, String> record : records) {
                        toObservedEvent(record).ifPresent(events::add);
                    }
                }
                if (System.currentTimeMillis() - lastRecordAt > idleTimeout.toMillis()) {
                    break;
                }
            }
        }

        return events;
    }

    private Optional<ObservedEvent> toObservedEvent(ConsumerRecord<String, String> record) {
        String eventId = header(record, "event_id");
        String eventType = header(record, "event_type");
        String transactionId = header(record, "transaction_id");
        if (eventId == null || eventType == null || transactionId == null) {
            return Optional.empty();
        }

        String correlationId = header(record, "correlation_id");
        String sourceService = header(record, "source_service");
        String occurredAtRaw = header(record, "occurred_at");
        Instant occurredAt = occurredAtRaw != null ? Instant.parse(occurredAtRaw) : Instant.ofEpochMilli(record.timestamp());

        String traceparent = header(record, "traceparent");
        String traceId = null;
        String spanId = null;
        if (traceparent != null) {
            String[] parts = traceparent.split("-");
            if (parts.length >= 3) {
                traceId = parts[1];
                spanId = parts[2];
            }
        }

        return Optional.of(new ObservedEvent(
                eventId, eventType, transactionId, correlationId, sourceService,
                occurredAt, record.key(), record.topic(), traceId, spanId
        ));
    }

    private String header(ConsumerRecord<String, String> record, String key) {
        Header header = record.headers().lastHeader(key);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
