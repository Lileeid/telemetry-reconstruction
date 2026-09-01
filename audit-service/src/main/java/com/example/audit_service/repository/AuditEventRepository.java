package com.example.audit_service.repository;

import com.example.audit_service.model.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    boolean existsByTopicAndPartitionAndKafkaOffset(String topic, Integer partition, Long kafkaOffset);

    List<AuditEvent> findByTransactionIdOrderByOccurredAtAsc(UUID transactionId);

    List<AuditEvent> findByCorrelationIdOrderByOccurredAtAsc(UUID correlationId);

    List<AuditEvent> findByKafkaKeyOrderByOccurredAtAsc(String kafkaKey);

    Optional<AuditEvent> findByEventId(UUID eventId);
}
