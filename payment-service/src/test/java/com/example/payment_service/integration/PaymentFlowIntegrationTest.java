package com.example.payment_service.integration;

import com.example.payment_service.dto.OrderCreatedEvent;
import com.example.payment_service.dto.OrderItem;
import com.example.payment_service.dto.OrderStatus;
import com.example.payment_service.dto.PaymentCompletedEvent;
import com.example.payment_service.model.PaymentStatus;
import com.example.payment_service.repository.PaymentRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EmbeddedKafka(topics = {"orders.created", "payments.completed", "payments.failed"}, partitions = 1)
@ActiveProfiles("test")
class PaymentFlowIntegrationTest {

    private static final String ORDERS_CREATED_TOPIC = "orders.created";
    private static final String PAYMENTS_COMPLETED_TOPIC = "payments.completed";
    private static final String PAYMENTS_FAILED_TOPIC = "payments.failed";
    private static final String SOURCE_SERVICE = "payment-service";
    private static final String PRODUCT_ID = "product-456";
    private static final String EVENT_TYPE_PAYMENT_COMPLETED = "PaymentCompleted";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PaymentRepository paymentRepository;

    private Consumer<String, String> completedConsumer;
    private Consumer<String, String> failedConsumer;

    @BeforeEach
    void setUp() {
        paymentRepository.deleteAll();

        completedConsumer = createConsumer(PAYMENTS_COMPLETED_TOPIC);
        failedConsumer = createConsumer(PAYMENTS_FAILED_TOPIC);
    }

    @AfterEach
    void tearDown() {
        if (completedConsumer != null) completedConsumer.close();
        if (failedConsumer != null) failedConsumer.close();
    }

    @Test
    void consumeOrderCreated_shouldPersistPaymentAndPublishPaymentCompletedEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        OrderCreatedEvent event = buildOrderCreatedEvent(orderId);

        sendOrderCreatedEvent(event);

        ConsumerRecord<String, String> completedRecord =
                KafkaTestUtils.getSingleRecord(
                        completedConsumer,
                        PAYMENTS_COMPLETED_TOPIC,
                        Duration.ofSeconds(10)
                );

        assertThat(completedRecord).isNotNull();
        assertThat(completedRecord.topic()).isEqualTo(PAYMENTS_COMPLETED_TOPIC);
        assertThat(completedRecord.key()).isEqualTo(orderId.toString());

        var completedEvent = objectMapper.readValue(
                completedRecord.value(),
                PaymentCompletedEvent.class
        );

        assertCompletedEventMatchesInput(completedEvent, event, orderId);

        assertCommonHeaders(
                completedRecord,
                completedEvent.eventId().toString(),
                EVENT_TYPE_PAYMENT_COMPLETED,
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                completedEvent.occurredAt()
        );

        var savedPayment = paymentRepository.findByOrderId(orderId);

        assertThat(savedPayment).isPresent();
        assertThat(savedPayment.get().getId()).isEqualTo(completedEvent.paymentId());
        assertThat(savedPayment.get().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(savedPayment.get().getOrderId()).isEqualTo(orderId);
        assertThat(savedPayment.get().getItems()).hasSize(1);
        assertThat(savedPayment.get().getItems().get(0).getProductId()).isEqualTo(PRODUCT_ID);
        assertThat(savedPayment.get().getItems().get(0).getQuantity()).isEqualTo(2);
        assertThat(savedPayment.get().getAmount()).isEqualByComparingTo(new BigDecimal("99.90"));
        assertThat(savedPayment.get().getCreatedAt()).isNotNull();
        assertThat(savedPayment.get().getProcessedAt())
                .isCloseTo(completedEvent.occurredAt(), within(1, ChronoUnit.MILLIS));

        assertThat(failedConsumer.poll(Duration.ofMillis(500)).isEmpty()).isTrue();
    }

    @Test
    void consumeOrderCreated_withMultipleItems_shouldPersistAllItemsAndPublishThemUnchangedInPaymentCompleted() throws Exception {
        UUID orderId = UUID.randomUUID();
        List<OrderItem> items = List.of(new OrderItem("prod-001", 1), new OrderItem("prod-002", 3));
        OrderCreatedEvent event = buildOrderCreatedEvent(orderId, items);

        sendOrderCreatedEvent(event);

        ConsumerRecord<String, String> completedRecord =
                KafkaTestUtils.getSingleRecord(
                        completedConsumer,
                        PAYMENTS_COMPLETED_TOPIC,
                        Duration.ofSeconds(10)
                );

        var completedEvent = objectMapper.readValue(completedRecord.value(), PaymentCompletedEvent.class);
        assertThat(completedEvent.items()).isEqualTo(items);

        var savedPayment = paymentRepository.findByOrderId(orderId).orElseThrow();
        assertThat(savedPayment.getItems()).hasSize(2);
        assertThat(savedPayment.getItems().get(0).getProductId()).isEqualTo("prod-001");
        assertThat(savedPayment.getItems().get(1).getProductId()).isEqualTo("prod-002");
    }

    @Test
    void getPaymentByOrderId_shouldReturn200() throws Exception {
        UUID orderId = UUID.randomUUID();
        var event = buildOrderCreatedEvent(orderId);

        sendOrderCreatedEvent(event);

        ConsumerRecord<String, String> completedRecord =
                KafkaTestUtils.getSingleRecord(
                        completedConsumer,
                        PAYMENTS_COMPLETED_TOPIC,
                        Duration.ofSeconds(10)
                );

        assertThat(completedRecord.key()).isEqualTo(orderId.toString());

        mockMvc.perform(get("/api/payments/by-order/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").isNotEmpty())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].productId").value(PRODUCT_ID))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.amount").value(99.90))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.processedAt").isNotEmpty());
    }

    @Test
    void getPaymentByOrderId_withMissingPayment_shouldReturn404() throws Exception {
        UUID randomId = UUID.randomUUID();

        mockMvc.perform(get("/api/payments/by-order/" + randomId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Payment not found"));
    }

    private OrderCreatedEvent buildOrderCreatedEvent(UUID orderId) {
        return buildOrderCreatedEvent(orderId, List.of(new OrderItem(PRODUCT_ID, 2)));
    }

    private OrderCreatedEvent buildOrderCreatedEvent(UUID orderId, List<OrderItem> items) {
        return new OrderCreatedEvent(
                UUID.randomUUID(),
                "OrderCreated",
                2,
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                orderId,
                "user-123",
                items,
                new BigDecimal("99.90"),
                OrderStatus.CREATED,
                "order-service",
                Instant.now()
        );
    }

    private void sendOrderCreatedEvent(OrderCreatedEvent event) throws Exception {
        var producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(producerProps);

        try (var producer = producerFactory.createProducer()) {
            var record = new org.apache.kafka.clients.producer.ProducerRecord<>(
                    ORDERS_CREATED_TOPIC,
                    event.orderId().toString(),
                    objectMapper.writeValueAsString(event)
            );

            producer.send(record).get();
        }
    }

    private Consumer<String, String> createConsumer(String topic) {
        var consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker,
                "payment-service-test-group-" + UUID.randomUUID(),
                true
        );
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");

        var consumer = new DefaultKafkaConsumerFactory<String, String>(consumerProps).createConsumer();
        consumer.subscribe(Collections.singletonList(topic));
        consumer.poll(Duration.ofMillis(1000));
        return consumer;
    }

    private void assertHeader(ConsumerRecord<String, String> record, String headerName, String expectedValue) {
        Header header = record.headers().lastHeader(headerName);
        assertThat(header).isNotNull();
        assertThat(new String(header.value(), StandardCharsets.UTF_8)).isEqualTo(expectedValue);
    }

    private void assertCommonHeaders(
            ConsumerRecord<String, String> record,
            String expectedEventId,
            String expectedEventType,
            UUID expectedTransactionId,
            UUID expectedCorrelationId,
            UUID expectedCausationId,
            Instant expectedOccurredAt
    ) {
        assertHeader(record, "event_id", expectedEventId);
        assertHeader(record, "event_type", expectedEventType);
        assertHeader(record, "event_version", "2");
        assertHeader(record, "transaction_id", expectedTransactionId.toString());
        assertHeader(record, "correlation_id", expectedCorrelationId.toString());
        assertHeader(record, "causation_id", expectedCausationId.toString());
        assertHeader(record, "source_service", SOURCE_SERVICE);
        assertHeader(record, "occurred_at", expectedOccurredAt.toString());
    }

    private void assertCompletedEventMatchesInput(
            PaymentCompletedEvent completedEvent,
            OrderCreatedEvent inputEvent,
            UUID orderId
    ) {
        assertThat(completedEvent.eventType()).isEqualTo(EVENT_TYPE_PAYMENT_COMPLETED);
        assertThat(completedEvent.eventVersion()).isEqualTo(2);
        assertThat(completedEvent.orderId()).isEqualTo(orderId);
        assertThat(completedEvent.items()).isEqualTo(inputEvent.items());
        assertThat(completedEvent.amount()).isEqualByComparingTo(inputEvent.amount());
        assertThat(completedEvent.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(completedEvent.sourceService()).isEqualTo(SOURCE_SERVICE);
        assertThat(completedEvent.transactionId()).isEqualTo(inputEvent.transactionId());
        assertThat(completedEvent.correlationId()).isEqualTo(inputEvent.correlationId());
        assertThat(completedEvent.causationId()).isEqualTo(inputEvent.eventId());
        assertThat(completedEvent.eventId()).isNotNull();
        assertThat(completedEvent.paymentId()).isNotNull();
        assertThat(completedEvent.occurredAt()).isNotNull();
    }
}
