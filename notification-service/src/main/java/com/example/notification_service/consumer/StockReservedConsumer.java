package com.example.notification_service.consumer;

import com.example.notification_service.dto.StockReservedEvent;
import com.example.notification_service.exception.NotificationProcessingException;
import com.example.notification_service.service.NotificationService;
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
public class StockReservedConsumer {

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "stock.reserved", groupId = "notification-service")
    public void consume(ConsumerRecord<String, String> record) {
        StockReservedEvent event;
        try {
            event = objectMapper.readValue(record.value(), StockReservedEvent.class);

            MDC.put("eventId", event.eventId().toString());
            MDC.put("transactionId", event.transactionId().toString());
            MDC.put("correlationId", event.correlationId().toString());

            log.info("StockReserved event received: eventId={}, orderId={}, paymentId={}, reservationId={}, transactionId={}, correlationId={}",
                    event.eventId(), event.orderId(), event.paymentId(), event.reservationId(),
                    event.transactionId(), event.correlationId());

        } catch (Exception ex) {
            log.error("Failed to deserialize StockReserved event from topic {}: {}",
                    record.topic(), ex.getMessage(), ex);
            throw new NotificationProcessingException("Failed to deserialize StockReserved event", ex);
        }

        try {
            notificationService.processStockReserved(event);
        } catch (Exception ex) {
            log.error("Failed to process StockReserved event: eventId={}, orderId={}, transactionId={}, correlationId={}",
                    event.eventId(), event.orderId(), event.transactionId(), event.correlationId(), ex);
            throw new NotificationProcessingException("Failed to process StockReserved event", ex);
        } finally {
            MDC.clear();
        }
    }
}
