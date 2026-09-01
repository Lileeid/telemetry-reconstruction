package com.example.audit_service.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_events")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditEvent {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID eventId;

    @Column(nullable = false)
    private String eventType;

    @Column(nullable = false)
    private Integer eventVersion;

    @Column(nullable = false)
    private UUID transactionId;

    @Column(nullable = false)
    private UUID correlationId;

    private UUID causationId;

    @Column(nullable = false)
    private String sourceService;

    @Column(nullable = false)
    private String topic;

    private String kafkaKey;

    @Column(nullable = false)
    private Integer partition;

    @Column(nullable = false)
    private Long kafkaOffset;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(columnDefinition = "TEXT")
    private String headersJson;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(nullable = false)
    private Instant receivedAt;
}
