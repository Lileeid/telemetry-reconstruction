package com.example.audit_service.integration;

import com.example.audit_service.repository.AuditEventRepository;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EmbeddedKafka(
    topics = {
        "orders.created",
        "payments.completed",
        "payments.failed",
        "stock.reserved",
        "stock.failed",
        "notifications.sent"
    },
    partitions = 1
)
@ActiveProfiles("test")
class AuditEventFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @BeforeEach
    void setUp() {
        auditEventRepository.deleteAll();
    }

    @Test
    void consumeOrderCreated_shouldPersistAuditEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String occurredAt = "2026-06-14T16:52:47.615Z";

        String payload = """
                {
                    "eventId": "%s",
                    "eventType": "OrderCreated",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": null,
                    "sourceService": "order-service",
                    "orderId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "amount": 99.90,
                    "status": "CREATED",
                    "occurredAt": "%s"
                }
                """.formatted(eventId, transactionId, correlationId, orderId, occurredAt);

        sendEvent("orders.created", orderId.toString(), payload);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var events = auditEventRepository.findByTransactionIdOrderByOccurredAtAsc(transactionId);
            assertThat(events).hasSize(1);
        });

        var savedEvent = auditEventRepository.findByEventId(eventId);
        assertThat(savedEvent).isPresent();
        assertThat(savedEvent.get().getTopic()).isEqualTo("orders.created");
        assertThat(savedEvent.get().getKafkaKey()).isEqualTo(orderId.toString());
        assertThat(savedEvent.get().getEventType()).isEqualTo("OrderCreated");
        assertThat(savedEvent.get().getEventId()).isEqualTo(eventId);
        assertThat(savedEvent.get().getTransactionId()).isEqualTo(transactionId);
        assertThat(savedEvent.get().getCorrelationId()).isEqualTo(correlationId);
        assertThat(savedEvent.get().getCausationId()).isNull();
        assertThat(savedEvent.get().getSourceService()).isEqualTo("order-service");
        assertThat(savedEvent.get().getPayload()).isNotBlank();
        assertThat(savedEvent.get().getHeadersJson()).isNotBlank();
        assertThat(savedEvent.get().getReceivedAt()).isNotNull();
    }

    @Test
    void consumeFullHappyPathEvents_shouldPersistAllEventsByTransactionId() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();

        UUID orderEventId = UUID.randomUUID();
        UUID paymentEventId = UUID.randomUUID();
        UUID stockEventId = UUID.randomUUID();
        UUID notificationEventId = UUID.randomUUID();

        String occurredAt = "2026-06-14T16:52:47.615Z";
        UUID paymentId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();

        String orderPayload = """
                {
                    "eventId": "%s",
                    "eventType": "OrderCreated",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": null,
                    "sourceService": "order-service",
                    "orderId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "amount": 99.90,
                    "status": "CREATED",
                    "occurredAt": "%s"
                }
                """.formatted(orderEventId, transactionId, UUID.randomUUID(), orderId, occurredAt);

        String paymentPayload = """
                {
                    "eventId": "%s",
                    "eventType": "PaymentCompleted",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": "%s",
                    "sourceService": "payment-service",
                    "orderId": "%s",
                    "paymentId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "amount": 99.90,
                    "status": "COMPLETED",
                    "occurredAt": "%s"
                }
                """.formatted(paymentEventId, transactionId, UUID.randomUUID(), orderEventId, orderId, paymentId, occurredAt);

        String stockPayload = """
                {
                    "eventId": "%s",
                    "eventType": "StockReserved",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": "%s",
                    "sourceService": "inventory-service",
                    "orderId": "%s",
                    "paymentId": "%s",
                    "reservationId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "status": "RESERVED",
                    "occurredAt": "%s"
                }
                """.formatted(stockEventId, transactionId, UUID.randomUUID(), paymentEventId, orderId, paymentId, reservationId, occurredAt);

        String notificationPayload = """
                {
                    "eventId": "%s",
                    "eventType": "NotificationSent",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": "%s",
                    "sourceService": "notification-service",
                    "orderId": "%s",
                    "paymentId": "%s",
                    "reservationId": "%s",
                    "notificationId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "type": "ORDER_CONFIRMED",
                    "status": "SENT",
                    "message": "Order confirmed",
                    "occurredAt": "%s"
                }
                """.formatted(notificationEventId, transactionId, UUID.randomUUID(), stockEventId, orderId, paymentId, reservationId, notificationId, occurredAt);

        sendEvent("orders.created", orderId.toString(), orderPayload);
        sendEvent("payments.completed", orderId.toString(), paymentPayload);
        sendEvent("stock.reserved", orderId.toString(), stockPayload);
        sendEvent("notifications.sent", orderId.toString(), notificationPayload);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var events = auditEventRepository.findByTransactionIdOrderByOccurredAtAsc(transactionId);
            assertThat(events).hasSize(4);
        });

        var events = auditEventRepository.findByTransactionIdOrderByOccurredAtAsc(transactionId);
        assertThat(events).hasSize(4);
        assertThat(events.get(0).getEventType()).isEqualTo("OrderCreated");
        assertThat(events.get(1).getEventType()).isEqualTo("PaymentCompleted");
        assertThat(events.get(2).getEventType()).isEqualTo("StockReserved");
        assertThat(events.get(3).getEventType()).isEqualTo("NotificationSent");

        assertThat(events.get(1).getCausationId()).isEqualTo(orderEventId);
        assertThat(events.get(2).getCausationId()).isEqualTo(paymentEventId);
        assertThat(events.get(3).getCausationId()).isEqualTo(stockEventId);

        for (var event : events) {
            assertThat(event.getTransactionId()).isEqualTo(transactionId);
        }
    }

    @Test
    void getAuditEventsByOrderId_shouldReturnEvents() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();

        String payload = """
                {
                    "eventId": "%s",
                    "eventType": "OrderCreated",
                    "eventVersion": 1,
                    "transactionId": "%s",
                    "correlationId": "%s",
                    "causationId": null,
                    "sourceService": "order-service",
                    "orderId": "%s",
                    "userId": "user-123",
                    "productId": "prod-001",
                    "quantity": 2,
                    "amount": 99.90,
                    "status": "CREATED",
                    "occurredAt": "2026-06-14T16:52:47.615Z"
                }
                """.formatted(UUID.randomUUID(), transactionId, UUID.randomUUID(), orderId);

        sendEvent("orders.created", orderId.toString(), payload);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            mockMvc.perform(get("/api/audit/events/by-order/" + orderId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isArray())
                    .andExpect(jsonPath("$.length()").value(1));
        });
    }

    @Test
    void getAuditEventByEventId_withMissingEvent_shouldReturn404() throws Exception {
        UUID randomEventId = UUID.randomUUID();

        mockMvc.perform(get("/api/audit/events/" + randomEventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Audit event not found"));
    }

    private void sendEvent(String topic, String key, String payload) throws Exception {
        var producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(producerProps);

        try (var producer = producerFactory.createProducer()) {
            var record = new org.apache.kafka.clients.producer.ProducerRecord<>(
                    topic, key, payload
            );
            producer.send(record).get();
        }
    }
}
