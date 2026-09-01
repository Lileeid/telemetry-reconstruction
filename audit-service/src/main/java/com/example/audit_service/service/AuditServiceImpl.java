package com.example.audit_service.service;

import com.example.audit_service.dto.EventMetadata;
import com.example.audit_service.exception.AuditProcessingException;
import com.example.audit_service.model.AuditEvent;
import com.example.audit_service.repository.AuditEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditServiceImpl implements AuditService {

    private final AuditEventRepository auditEventRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public void recordEvent(ConsumerRecord<String, String> record) {
        EventMetadata metadata = extractMetadata(record.value());

        MDC.put("eventId", metadata.eventId().toString());
        MDC.put("transactionId", metadata.transactionId().toString());
        MDC.put("correlationId", metadata.correlationId().toString());
        try {
            String headersJson = headersToJson(record.headers());

            if (auditEventRepository.existsByTopicAndPartitionAndKafkaOffset(
                    record.topic(), record.partition(), record.offset())) {
                log.warn("Duplicate audit event, skipping: topic={}, partition={}, kafkaOffset={}, eventId={}",
                        record.topic(), record.partition(), record.offset(), metadata.eventId());
                return;
            }

            AuditEvent auditEvent = AuditEvent.builder()
                    .id(UUID.randomUUID())
                    .eventId(metadata.eventId())
                    .eventType(metadata.eventType())
                    .eventVersion(metadata.eventVersion())
                    .transactionId(metadata.transactionId())
                    .correlationId(metadata.correlationId())
                    .causationId(metadata.causationId())
                    .sourceService(metadata.sourceService())
                    .topic(record.topic())
                    .kafkaKey(record.key())
                    .partition(record.partition())
                    .kafkaOffset(record.offset())
                    .payload(record.value())
                    .headersJson(headersJson)
                    .occurredAt(metadata.occurredAt())
                    .receivedAt(Instant.now())
                    .build();

            auditEventRepository.save(auditEvent);

            log.info("Audit event saved: eventId={}, eventType={}, topic={}, kafkaKey={}, transactionId={}, correlationId={}, causationId={}, kafkaOffset={}",
                    auditEvent.getEventId(), auditEvent.getEventType(), auditEvent.getTopic(),
                    auditEvent.getKafkaKey(), auditEvent.getTransactionId(),
                    auditEvent.getCorrelationId(), auditEvent.getCausationId(), auditEvent.getKafkaOffset());
        } finally {
            MDC.clear();
        }
    }

    EventMetadata extractMetadata(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);

            UUID eventId = UUID.fromString(root.get("eventId").asText());
            String eventType = root.get("eventType").asText();
            Integer eventVersion = root.get("eventVersion").asInt();
            UUID transactionId = UUID.fromString(root.get("transactionId").asText());
            UUID correlationId = UUID.fromString(root.get("correlationId").asText());
            String sourceService = root.get("sourceService").asText();
            Instant occurredAt = Instant.parse(root.get("occurredAt").asText());

            UUID causationId = null;
            JsonNode causationNode = root.get("causationId");
            if (causationNode != null && !causationNode.isNull() && !causationNode.asText().isBlank()) {
                causationId = UUID.fromString(causationNode.asText());
            }

            return new EventMetadata(
                    eventId, eventType, eventVersion, transactionId,
                    correlationId, causationId, sourceService, occurredAt
            );
        } catch (AuditProcessingException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AuditProcessingException("Failed to extract metadata from payload", ex);
        }
    }

    String headersToJson(org.apache.kafka.common.header.Headers headers) {
        try {
            Map<String, String> headerMap = new HashMap<>();
            for (Header header : headers) {
                headerMap.put(header.key(), new String(header.value(), StandardCharsets.UTF_8));
            }
            return objectMapper.writeValueAsString(headerMap);
        } catch (Exception ex) {
            log.warn("Failed to convert headers to JSON: {}", ex.getMessage());
            return "{}";
        }
    }
}
