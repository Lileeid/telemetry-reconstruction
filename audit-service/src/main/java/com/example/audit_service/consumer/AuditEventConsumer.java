package com.example.audit_service.consumer;

import com.example.audit_service.exception.AuditProcessingException;
import com.example.audit_service.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuditEventConsumer {

    private final AuditService auditService;

    @KafkaListener(
        topics = {
            "${app.kafka.topics.orders-created}",
            "${app.kafka.topics.payments-completed}",
            "${app.kafka.topics.payments-failed}",
            "${app.kafka.topics.stock-reserved}",
            "${app.kafka.topics.stock-failed}",
            "${app.kafka.topics.notifications-sent}"
        },
        groupId = "audit-service"
    )
    public void consume(ConsumerRecord<String, String> record) {
        try {
            log.info("Kafka event received: topic={}, partition={}, offset={}, key={}",
                    record.topic(), record.partition(), record.offset(), record.key());

            auditService.recordEvent(record);

        } catch (AuditProcessingException ex) {
            log.error("Failed to process audit event from topic={}, partition={}, offset={}: {}",
                    record.topic(), record.partition(), record.offset(), ex.getMessage(), ex);
            throw ex;
        } catch (Exception ex) {
            log.error("Failed to process audit event from topic={}, partition={}, offset={}: {}",
                    record.topic(), record.partition(), record.offset(), ex.getMessage(), ex);
            throw new AuditProcessingException("Failed to process audit event", ex);
        }
    }
}
