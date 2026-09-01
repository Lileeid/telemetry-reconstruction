package com.example.audit_service.dto;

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
public class AuditEventResponse {

    private UUID id;
    private UUID eventId;
    private String eventType;
    private Integer eventVersion;
    private UUID transactionId;
    private UUID correlationId;
    private UUID causationId;
    private String sourceService;
    private String topic;
    private String kafkaKey;
    private Integer partition;
    private Long kafkaOffset;
    private String payload;
    private String headersJson;
    private Instant occurredAt;
    private Instant receivedAt;
}
