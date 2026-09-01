package com.example.inventory_service.consumer;

import com.example.inventory_service.dto.PaymentCompletedEvent;
import com.example.inventory_service.exception.InventoryProcessingException;
import com.example.inventory_service.service.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentCompletedConsumer {

    private final InventoryService inventoryService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "payments.completed", groupId = "inventory-service")
    public void consume(ConsumerRecord<String, String> record) {
        try {
            PaymentCompletedEvent event = objectMapper.readValue(record.value(), PaymentCompletedEvent.class);

            MDC.put("eventId", event.eventId().toString());
            MDC.put("transactionId", event.transactionId().toString());
            MDC.put("correlationId", event.correlationId().toString());

            log.info("PaymentCompleted event received: eventId={}, orderId={}, paymentId={}, transactionId={}, correlationId={}",
                    event.eventId(), event.orderId(), event.paymentId(), event.transactionId(), event.correlationId());

            inventoryService.processPaymentCompleted(event);

        } catch (Exception ex) {
            log.error("Failed to deserialize PaymentCompleted event from topic {}: {}",
                    record.topic(), ex.getMessage(), ex);
            throw new InventoryProcessingException("Failed to process inventory", ex);
        } finally {
            MDC.clear();
        }
    }
}
