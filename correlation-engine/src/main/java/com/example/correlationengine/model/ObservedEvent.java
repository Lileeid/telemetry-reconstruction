package com.example.correlationengine.model;

import java.time.Instant;

public record ObservedEvent(
        String eventId,
        String eventType,
        String transactionId,
        String correlationId,
        String sourceService,
        Instant occurredAt,
        String kafkaKey,
        String topic,
        String traceId,
        String spanId
) {
}
