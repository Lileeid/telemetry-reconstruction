package com.example.payment_service.consumer;

import com.example.payment_service.dto.OrderCreatedEvent;
import com.example.payment_service.exception.PaymentProcessingException;
import com.example.payment_service.service.PaymentService;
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
public class OrderCreatedConsumer {

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "orders.created", groupId = "payment-service")
    public void consume(ConsumerRecord<String, String> record) {
        try {
            OrderCreatedEvent event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);

            MDC.put("eventId", event.eventId().toString());
            MDC.put("transactionId", event.transactionId().toString());
            MDC.put("correlationId", event.correlationId().toString());

            log.info("OrderCreated event received: eventId={}, orderId={}, transactionId={}, correlationId={}",
                    event.eventId(), event.orderId(), event.transactionId(), event.correlationId());

            paymentService.processOrderCreated(event);

        } catch (Exception ex) {
            log.error("Failed to deserialize OrderCreated event from topic {}: {}",
                    record.topic(), ex.getMessage(), ex);
            throw new PaymentProcessingException("Failed to process payment", ex);
        } finally {
            MDC.clear();
        }
    }
}
