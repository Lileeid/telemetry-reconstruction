package com.example.audit_service.service;

import org.apache.kafka.clients.consumer.ConsumerRecord;

public interface AuditService {

    void recordEvent(ConsumerRecord<String, String> record);
}
