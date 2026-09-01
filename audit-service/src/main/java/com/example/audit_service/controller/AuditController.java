package com.example.audit_service.controller;

import com.example.audit_service.dto.AuditEventResponse;
import com.example.audit_service.exception.AuditEventNotFoundException;
import com.example.audit_service.mapper.AuditMapper;
import com.example.audit_service.model.AuditEvent;
import com.example.audit_service.repository.AuditEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditEventRepository auditEventRepository;
    private final AuditMapper auditMapper;

    @GetMapping("/events/by-transaction/{transactionId}")
    public ResponseEntity<List<AuditEventResponse>> getByTransactionId(@PathVariable UUID transactionId) {
        List<AuditEvent> events = auditEventRepository.findByTransactionIdOrderByOccurredAtAsc(transactionId);
        return ResponseEntity.ok(auditMapper.toResponseList(events));
    }

    @GetMapping("/events/by-correlation/{correlationId}")
    public ResponseEntity<List<AuditEventResponse>> getByCorrelationId(@PathVariable UUID correlationId) {
        List<AuditEvent> events = auditEventRepository.findByCorrelationIdOrderByOccurredAtAsc(correlationId);
        return ResponseEntity.ok(auditMapper.toResponseList(events));
    }

    @GetMapping("/events/by-order/{orderId}")
    public ResponseEntity<List<AuditEventResponse>> getByOrderId(@PathVariable UUID orderId) {
        List<AuditEvent> events = auditEventRepository.findByKafkaKeyOrderByOccurredAtAsc(orderId.toString());
        return ResponseEntity.ok(auditMapper.toResponseList(events));
    }

    @GetMapping("/events/{eventId}")
    public ResponseEntity<AuditEventResponse> getByEventId(@PathVariable UUID eventId) {
        AuditEvent event = auditEventRepository.findByEventId(eventId)
                .orElseThrow(() -> new AuditEventNotFoundException("Audit event not found"));
        return ResponseEntity.ok(auditMapper.toResponse(event));
    }
}
