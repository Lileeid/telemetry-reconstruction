package com.example.inventory_service.integration;

import com.example.inventory_service.dto.OrderItem;
import com.example.inventory_service.dto.PaymentCompletedEvent;
import com.example.inventory_service.dto.PaymentStatus;
import com.example.inventory_service.dto.StockFailedEvent;
import com.example.inventory_service.dto.StockReservedEvent;
import com.example.inventory_service.model.InventoryItem;
import com.example.inventory_service.model.StockFailureReason;
import com.example.inventory_service.model.StockReservation;
import com.example.inventory_service.model.StockReservationStatus;
import com.example.inventory_service.repository.InventoryItemRepository;
import com.example.inventory_service.repository.StockReservationRepository;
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
@EmbeddedKafka(topics = {"payments.completed", "stock.reserved", "stock.failed"}, partitions = 1)
@ActiveProfiles("test")
class InventoryFlowIntegrationTest {

    private static final String PAYMENTS_COMPLETED_TOPIC = "payments.completed";
    private static final String STOCK_RESERVED_TOPIC = "stock.reserved";
    private static final String STOCK_FAILED_TOPIC = "stock.failed";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InventoryItemRepository inventoryItemRepository;

    @Autowired
    private StockReservationRepository stockReservationRepository;

    private Consumer<String, String> reservedConsumer;
    private Consumer<String, String> failedConsumer;

    @BeforeEach
    void setUp() {
        stockReservationRepository.deleteAll();
        inventoryItemRepository.deleteAll();

        initInventory("prod-001", 100, 0);

        reservedConsumer = createConsumer(STOCK_RESERVED_TOPIC);
        failedConsumer = createConsumer(STOCK_FAILED_TOPIC);
    }

    @AfterEach
    void tearDown() {
        if (reservedConsumer != null) reservedConsumer.close();
        if (failedConsumer != null) failedConsumer.close();
    }

    @Test
    void consumePaymentCompleted_shouldReserveStockPersistReservationAndPublishStockReservedEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, "prod-001", 5);

        sendPaymentCompletedEvent(event);

        ConsumerRecord<String, String> completedRecord =
                KafkaTestUtils.getSingleRecord(reservedConsumer, STOCK_RESERVED_TOPIC, Duration.ofSeconds(10));

        assertThat(completedRecord).isNotNull();
        assertThat(completedRecord.topic()).isEqualTo(STOCK_RESERVED_TOPIC);
        assertThat(completedRecord.key()).isEqualTo(orderId.toString());

        var reservedEvent = objectMapper.readValue(completedRecord.value(), StockReservedEvent.class);
        assertThat(reservedEvent.eventType()).isEqualTo("StockReserved");
        assertThat(reservedEvent.eventVersion()).isEqualTo(1);
        assertThat(reservedEvent.orderId()).isEqualTo(orderId);
        assertThat(reservedEvent.productId()).isEqualTo("prod-001");
        assertThat(reservedEvent.quantity()).isEqualTo(5);
        assertThat(reservedEvent.status()).isEqualTo(StockReservationStatus.RESERVED);
        assertThat(reservedEvent.sourceService()).isEqualTo("inventory-service");
        assertThat(reservedEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(reservedEvent.correlationId()).isEqualTo(event.correlationId());
        assertThat(reservedEvent.causationId()).isEqualTo(event.eventId());
        assertThat(reservedEvent.reservationId()).isNotNull();
        assertThat(reservedEvent.occurredAt()).isNotNull();

        assertCommonHeaders(completedRecord,
                reservedEvent.eventId().toString(),
                "StockReserved",
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                reservedEvent.occurredAt());

        var savedReservation = stockReservationRepository.findByOrderId(orderId);
        assertThat(savedReservation).isPresent();
        assertThat(savedReservation.get().getId()).isEqualTo(reservedEvent.reservationId());
        assertThat(savedReservation.get().getStatus()).isEqualTo(StockReservationStatus.RESERVED);
        assertThat(savedReservation.get().getProductId()).isEqualTo("prod-001");
        assertThat(savedReservation.get().getQuantity()).isEqualTo(5);
        assertThat(savedReservation.get().getPaymentId()).isEqualTo(event.paymentId());
        assertThat(savedReservation.get().getProcessedAt())
                .isCloseTo(reservedEvent.occurredAt(), within(1, ChronoUnit.MILLIS));

        var savedItem = inventoryItemRepository.findById("prod-001");
        assertThat(savedItem).isPresent();
        assertThat(savedItem.get().getAvailableQuantity()).isEqualTo(95);
        assertThat(savedItem.get().getReservedQuantity()).isEqualTo(5);

        assertThat(failedConsumer.poll(Duration.ofMillis(500)).isEmpty()).isTrue();
    }

    @Test
    void consumePaymentCompleted_withInsufficientStock_shouldPersistFailedReservationAndPublishStockFailedEvent() throws Exception {
        initInventory("prod-002", 2, 0);

        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, "prod-002", 10);

        sendPaymentCompletedEvent(event);

        ConsumerRecord<String, String> failedRecord =
                KafkaTestUtils.getSingleRecord(failedConsumer, STOCK_FAILED_TOPIC, Duration.ofSeconds(10));

        assertThat(failedRecord).isNotNull();
        assertThat(failedRecord.topic()).isEqualTo(STOCK_FAILED_TOPIC);
        assertThat(failedRecord.key()).isEqualTo(orderId.toString());

        var failedEvent = objectMapper.readValue(failedRecord.value(), StockFailedEvent.class);
        assertThat(failedEvent.eventType()).isEqualTo("StockFailed");
        assertThat(failedEvent.eventVersion()).isEqualTo(1);
        assertThat(failedEvent.orderId()).isEqualTo(orderId);
        assertThat(failedEvent.productId()).isEqualTo("prod-002");
        assertThat(failedEvent.quantity()).isEqualTo(10);
        assertThat(failedEvent.status()).isEqualTo(StockReservationStatus.FAILED);
        assertThat(failedEvent.failureReason()).isEqualTo(StockFailureReason.INSUFFICIENT_STOCK);
        assertThat(failedEvent.sourceService()).isEqualTo("inventory-service");
        assertThat(failedEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(failedEvent.correlationId()).isEqualTo(event.correlationId());
        assertThat(failedEvent.causationId()).isEqualTo(event.eventId());
        assertThat(failedEvent.reservationId()).isNotNull();
        assertThat(failedEvent.occurredAt()).isNotNull();

        assertCommonHeaders(failedRecord,
                failedEvent.eventId().toString(),
                "StockFailed",
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                failedEvent.occurredAt());

        var savedReservation = stockReservationRepository.findByOrderId(orderId);
        assertThat(savedReservation).isPresent();
        assertThat(savedReservation.get().getId()).isEqualTo(failedEvent.reservationId());
        assertThat(savedReservation.get().getStatus()).isEqualTo(StockReservationStatus.FAILED);
        assertThat(savedReservation.get().getFailureReason()).isEqualTo(StockFailureReason.INSUFFICIENT_STOCK);
        assertThat(savedReservation.get().getProcessedAt())
                .isCloseTo(failedEvent.occurredAt(), within(1, ChronoUnit.MILLIS));

        var savedItem = inventoryItemRepository.findById("prod-002");
        assertThat(savedItem).isPresent();
        assertThat(savedItem.get().getAvailableQuantity()).isEqualTo(2);
        assertThat(savedItem.get().getReservedQuantity()).isEqualTo(0);

        assertThat(reservedConsumer.poll(Duration.ofMillis(500)).isEmpty()).isTrue();
    }

    @Test
    void consumePaymentCompleted_withUnknownProduct_shouldPublishStockFailedEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, "prod-999", 1);

        sendPaymentCompletedEvent(event);

        ConsumerRecord<String, String> failedRecord =
                KafkaTestUtils.getSingleRecord(failedConsumer, STOCK_FAILED_TOPIC, Duration.ofSeconds(10));

        assertThat(failedRecord).isNotNull();

        var failedEvent = objectMapper.readValue(failedRecord.value(), StockFailedEvent.class);
        assertThat(failedEvent.failureReason()).isEqualTo(StockFailureReason.PRODUCT_NOT_FOUND);
        assertThat(failedEvent.status()).isEqualTo(StockReservationStatus.FAILED);
        assertThat(failedEvent.causationId()).isEqualTo(event.eventId());
        assertThat(failedEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(failedEvent.correlationId()).isEqualTo(event.correlationId());
        assertThat(failedEvent.reservationId()).isNotNull();
        assertThat(failedEvent.occurredAt()).isNotNull();

        assertCommonHeaders(failedRecord,
                failedEvent.eventId().toString(),
                "StockFailed",
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                failedEvent.occurredAt());

        var savedReservation = stockReservationRepository.findByOrderId(orderId);
        assertThat(savedReservation).isPresent();
        assertThat(savedReservation.get().getId()).isEqualTo(failedEvent.reservationId());
        assertThat(savedReservation.get().getStatus()).isEqualTo(StockReservationStatus.FAILED);
        assertThat(savedReservation.get().getFailureReason()).isEqualTo(StockFailureReason.PRODUCT_NOT_FOUND);
        assertThat(savedReservation.get().getProcessedAt())
                .isCloseTo(failedEvent.occurredAt(), within(1, ChronoUnit.MILLIS));

        assertThat(reservedConsumer.poll(Duration.ofMillis(500)).isEmpty()).isTrue();
    }

    @Test
    void consumePaymentCompleted_withMultipleItems_shouldReserveStockForEachItemAndPublishOneStockReservedEventPerItem() throws Exception {
        initInventory("prod-002", 100, 0);

        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, List.of(
                new OrderItem("prod-001", 3),
                new OrderItem("prod-002", 2)
        ));

        sendPaymentCompletedEvent(event);

        ConsumerRecord<String, String> firstRecord =
                KafkaTestUtils.getSingleRecord(reservedConsumer, STOCK_RESERVED_TOPIC, Duration.ofSeconds(10));
        ConsumerRecord<String, String> secondRecord =
                KafkaTestUtils.getSingleRecord(reservedConsumer, STOCK_RESERVED_TOPIC, Duration.ofSeconds(10));

        var firstEvent = objectMapper.readValue(firstRecord.value(), StockReservedEvent.class);
        var secondEvent = objectMapper.readValue(secondRecord.value(), StockReservedEvent.class);

        assertThat(firstEvent.eventId()).isNotEqualTo(secondEvent.eventId());
        assertThat(firstEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(secondEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(firstEvent.causationId()).isEqualTo(event.eventId());
        assertThat(secondEvent.causationId()).isEqualTo(event.eventId());
        assertThat(firstEvent.productId()).isEqualTo("prod-001");
        assertThat(firstEvent.quantity()).isEqualTo(3);
        assertThat(secondEvent.productId()).isEqualTo("prod-002");
        assertThat(secondEvent.quantity()).isEqualTo(2);

        List<StockReservation> reservations = stockReservationRepository.findAllByOrderId(orderId);
        assertThat(reservations).hasSize(2);

        var prod001 = inventoryItemRepository.findById("prod-001").orElseThrow();
        assertThat(prod001.getAvailableQuantity()).isEqualTo(97);
        var prod002 = inventoryItemRepository.findById("prod-002").orElseThrow();
        assertThat(prod002.getAvailableQuantity()).isEqualTo(98);

        assertThat(failedConsumer.poll(Duration.ofMillis(500)).isEmpty()).isTrue();
    }

    @Test
    void consumeDuplicatePaymentCompleted_shouldNotCreateSecondReservationOrPublishSecondEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, "prod-001", 5);

        sendPaymentCompletedEvent(event);

        ConsumerRecord<String, String> firstRecord = KafkaTestUtils.getSingleRecord(
                reservedConsumer,
                STOCK_RESERVED_TOPIC,
                Duration.ofSeconds(10)
        );

        assertThat(firstRecord).isNotNull();
        assertThat(firstRecord.key()).isEqualTo(orderId.toString());

        sendPaymentCompletedEvent(event);

        assertThat(reservedConsumer.poll(Duration.ofSeconds(2)).isEmpty()).isTrue();
        assertThat(failedConsumer.poll(Duration.ofSeconds(2)).isEmpty()).isTrue();

        assertThat(stockReservationRepository.countByOrderId(orderId)).isEqualTo(1);

        var reservation = stockReservationRepository.findByOrderId(orderId);
        assertThat(reservation).isPresent();
        assertThat(reservation.get().getStatus()).isEqualTo(StockReservationStatus.RESERVED);
        assertThat(reservation.get().getQuantity()).isEqualTo(5);

        var item = inventoryItemRepository.findById("prod-001");
        assertThat(item).isPresent();
        assertThat(item.get().getAvailableQuantity()).isEqualTo(95);
        assertThat(item.get().getReservedQuantity()).isEqualTo(5);
    }

    @Test
    void getReservationByOrderId_shouldReturn200() throws Exception {
        UUID orderId = UUID.randomUUID();
        PaymentCompletedEvent event = buildPaymentCompletedEvent(orderId, "prod-001", 5);

        sendPaymentCompletedEvent(event);

        KafkaTestUtils.getSingleRecord(reservedConsumer, STOCK_RESERVED_TOPIC, Duration.ofSeconds(10));

        mockMvc.perform(get("/api/inventory/reservations/by-order/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.productId").value("prod-001"))
                .andExpect(jsonPath("$.quantity").value(5))
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.processedAt").isNotEmpty());
    }

    @Test
    void getReservationByOrderId_withMissingReservation_shouldReturn404() throws Exception {
        UUID randomId = UUID.randomUUID();

        mockMvc.perform(get("/api/inventory/reservations/by-order/" + randomId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Stock reservation not found"));
    }

    @Test
    void getInventoryItem_shouldReturn200() throws Exception {
        mockMvc.perform(get("/api/inventory/prod-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value("prod-001"))
                .andExpect(jsonPath("$.availableQuantity").value(100))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());
    }

    @Test
    void getInventoryItem_withMissingProduct_shouldReturn404() throws Exception {
        mockMvc.perform(get("/api/inventory/prod-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Inventory item not found"));
    }

    private void initInventory(String productId, int available, int reserved) {
        InventoryItem item = InventoryItem.builder()
                .productId(productId)
                .availableQuantity(available)
                .reservedQuantity(reserved)
                .updatedAt(Instant.now())
                .build();
        inventoryItemRepository.save(item);
    }

    private PaymentCompletedEvent buildPaymentCompletedEvent(UUID orderId, String productId, int quantity) {
        return buildPaymentCompletedEvent(orderId, List.of(new OrderItem(productId, quantity)));
    }

    private PaymentCompletedEvent buildPaymentCompletedEvent(UUID orderId, List<OrderItem> items) {
        return new PaymentCompletedEvent(
                UUID.randomUUID(),
                "PaymentCompleted",
                2,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                "user-123",
                items,
                new BigDecimal("99.90"),
                PaymentStatus.COMPLETED,
                "payment-service",
                Instant.now()
        );
    }

    private void sendPaymentCompletedEvent(PaymentCompletedEvent event) throws Exception {
        var producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(producerProps);

        try (var producer = producerFactory.createProducer()) {
            var record = new org.apache.kafka.clients.producer.ProducerRecord<>(
                    PAYMENTS_COMPLETED_TOPIC,
                    event.orderId().toString(),
                    objectMapper.writeValueAsString(event)
            );
            producer.send(record).get();
        }
    }

    private Consumer<String, String> createConsumer(String topic) {
        var consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker,
                "inventory-service-test-group-" + UUID.randomUUID(),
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
        assertHeader(record, "event_version", "1");
        assertHeader(record, "transaction_id", expectedTransactionId.toString());
        assertHeader(record, "correlation_id", expectedCorrelationId.toString());
        assertHeader(record, "causation_id", expectedCausationId.toString());
        assertHeader(record, "source_service", "inventory-service");
        assertHeader(record, "occurred_at", expectedOccurredAt.toString());
    }
}
