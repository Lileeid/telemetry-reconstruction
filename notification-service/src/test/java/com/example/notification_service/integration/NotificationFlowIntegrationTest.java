package com.example.notification_service.integration;

import com.example.notification_service.dto.StockReservedEvent;
import com.example.notification_service.dto.StockReservationStatus;
import com.example.notification_service.dto.NotificationSentEvent;
import com.example.notification_service.model.NotificationStatus;
import com.example.notification_service.model.NotificationType;
import com.example.notification_service.repository.NotificationRepository;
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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EmbeddedKafka(topics = {"stock.reserved", "notifications.sent"}, partitions = 1)
@ActiveProfiles("test")
class NotificationFlowIntegrationTest {

    private static final String STOCK_RESERVED_TOPIC = "stock.reserved";
    private static final String NOTIFICATIONS_SENT_TOPIC = "notifications.sent";
    private static final String SOURCE_SERVICE = "notification-service";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NotificationRepository notificationRepository;

    private Consumer<String, String> sentConsumer;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();

        sentConsumer = createConsumer(NOTIFICATIONS_SENT_TOPIC);
    }

    @AfterEach
    void tearDown() {
        if (sentConsumer != null) sentConsumer.close();
    }

    @Test
    void consumeStockReserved_shouldPersistNotificationAndPublishNotificationSentEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        StockReservedEvent event = buildStockReservedEvent(orderId, "product-456", 2);

        sendStockReservedEvent(event);

        ConsumerRecord<String, String> sentRecord =
                KafkaTestUtils.getSingleRecord(
                        sentConsumer,
                        NOTIFICATIONS_SENT_TOPIC,
                        Duration.ofSeconds(10)
                );

        assertThat(sentRecord).isNotNull();
        assertThat(sentRecord.topic()).isEqualTo(NOTIFICATIONS_SENT_TOPIC);
        assertThat(sentRecord.key()).isEqualTo(orderId.toString());

        var sentEvent = objectMapper.readValue(
                sentRecord.value(),
                NotificationSentEvent.class
        );

        assertThat(sentEvent.eventType()).isEqualTo("NotificationSent");
        assertThat(sentEvent.eventVersion()).isEqualTo(1);
        assertThat(sentEvent.orderId()).isEqualTo(orderId);
        assertThat(sentEvent.paymentId()).isEqualTo(event.paymentId());
        assertThat(sentEvent.reservationId()).isEqualTo(event.reservationId());
        assertThat(sentEvent.notificationId()).isNotNull();
        assertThat(sentEvent.userId()).isEqualTo(event.userId());
        assertThat(sentEvent.productId()).isEqualTo(event.productId());
        assertThat(sentEvent.quantity()).isEqualTo(event.quantity());
        assertThat(sentEvent.type()).isEqualTo(NotificationType.ORDER_CONFIRMED);
        assertThat(sentEvent.status()).isEqualTo(NotificationStatus.SENT);
        assertThat(sentEvent.message()).isNotBlank();
        assertThat(sentEvent.sourceService()).isEqualTo(SOURCE_SERVICE);
        assertThat(sentEvent.transactionId()).isEqualTo(event.transactionId());
        assertThat(sentEvent.correlationId()).isEqualTo(event.correlationId());
        assertThat(sentEvent.causationId()).isEqualTo(event.eventId());
        assertThat(sentEvent.eventId()).isNotNull();
        assertThat(sentEvent.occurredAt()).isNotNull();

        assertCommonHeaders(
                sentRecord,
                sentEvent.eventId().toString(),
                "NotificationSent",
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                sentEvent.occurredAt()
        );

        var savedNotification = notificationRepository.findByOrderId(orderId);

        assertThat(savedNotification).isPresent();
        assertThat(savedNotification.get().getId()).isEqualTo(sentEvent.notificationId());
        assertThat(savedNotification.get().getStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(savedNotification.get().getOrderId()).isEqualTo(orderId);
        assertThat(savedNotification.get().getPaymentId()).isEqualTo(event.paymentId());
        assertThat(savedNotification.get().getReservationId()).isEqualTo(event.reservationId());
        assertThat(savedNotification.get().getProductId()).isEqualTo("product-456");
        assertThat(savedNotification.get().getQuantity()).isEqualTo(2);
        assertThat(savedNotification.get().getMessage()).isNotBlank();
        assertThat(savedNotification.get().getCreatedAt()).isNotNull();
        assertThat(savedNotification.get().getSentAt())
                .isCloseTo(sentEvent.occurredAt(), within(1, ChronoUnit.MILLIS));
    }

    @Test
    void consumeStockReserved_withTwoReservationsForSameOrder_shouldPublishTwoNotificationSentEventsIndependently() throws Exception {
        UUID orderId = UUID.randomUUID();
        StockReservedEvent firstItemEvent = buildStockReservedEvent(orderId, "prod-001", 1);
        StockReservedEvent secondItemEvent = buildStockReservedEvent(orderId, "prod-002", 3);

        sendStockReservedEvent(firstItemEvent);
        sendStockReservedEvent(secondItemEvent);

        ConsumerRecord<String, String> firstRecord =
                KafkaTestUtils.getSingleRecord(sentConsumer, NOTIFICATIONS_SENT_TOPIC, Duration.ofSeconds(10));
        ConsumerRecord<String, String> secondRecord =
                KafkaTestUtils.getSingleRecord(sentConsumer, NOTIFICATIONS_SENT_TOPIC, Duration.ofSeconds(10));

        var firstSentEvent = objectMapper.readValue(firstRecord.value(), NotificationSentEvent.class);
        var secondSentEvent = objectMapper.readValue(secondRecord.value(), NotificationSentEvent.class);

        assertThat(firstSentEvent.notificationId()).isNotEqualTo(secondSentEvent.notificationId());
        assertThat(firstSentEvent.reservationId()).isEqualTo(firstItemEvent.reservationId());
        assertThat(secondSentEvent.reservationId()).isEqualTo(secondItemEvent.reservationId());
        assertThat(firstSentEvent.causationId()).isEqualTo(firstItemEvent.eventId());
        assertThat(secondSentEvent.causationId()).isEqualTo(secondItemEvent.eventId());

        assertThat(notificationRepository.countByOrderId(orderId)).isEqualTo(2);
        var notifications = notificationRepository.findAllByOrderId(orderId);
        assertThat(notifications).hasSize(2);
        assertThat(notifications)
                .extracting("reservationId")
                .containsExactlyInAnyOrder(firstItemEvent.reservationId(), secondItemEvent.reservationId());
    }

    @Test
    void consumeDuplicateStockReserved_shouldNotCreateSecondNotificationOrPublishSecondEvent() throws Exception {
        UUID orderId = UUID.randomUUID();
        StockReservedEvent event = buildStockReservedEvent(orderId, "product-456", 2);

        sendStockReservedEvent(event);

        ConsumerRecord<String, String> firstRecord =
                KafkaTestUtils.getSingleRecord(
                        sentConsumer,
                        NOTIFICATIONS_SENT_TOPIC,
                        Duration.ofSeconds(10)
                );

        assertThat(firstRecord).isNotNull();
        assertThat(firstRecord.key()).isEqualTo(orderId.toString());

        sendStockReservedEvent(event);

        assertThat(sentConsumer.poll(Duration.ofSeconds(2)).isEmpty()).isTrue();
        assertThat(notificationRepository.countByOrderId(orderId)).isEqualTo(1);

        var notification = notificationRepository.findByOrderId(orderId);
        assertThat(notification).isPresent();
        assertThat(notification.get().getStatus()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void getNotificationByOrderId_shouldReturn200() throws Exception {
        UUID orderId = UUID.randomUUID();
        var event = buildStockReservedEvent(orderId, "product-456", 2);

        sendStockReservedEvent(event);

        KafkaTestUtils.getSingleRecord(sentConsumer, NOTIFICATIONS_SENT_TOPIC, Duration.ofSeconds(10));

        mockMvc.perform(get("/api/notifications/by-order/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.paymentId").value(event.paymentId().toString()))
                .andExpect(jsonPath("$.reservationId").value(event.reservationId().toString()))
                .andExpect(jsonPath("$.userId").value("user-123"))
                .andExpect(jsonPath("$.productId").value("product-456"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.type").value("ORDER_CONFIRMED"))
                .andExpect(jsonPath("$.status").value("SENT"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.sentAt").isNotEmpty());
    }

    @Test
    void getNotificationByOrderId_withMissingNotification_shouldReturn404() throws Exception {
        UUID randomId = UUID.randomUUID();

        mockMvc.perform(get("/api/notifications/by-order/" + randomId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Notification not found"));
    }

    private StockReservedEvent buildStockReservedEvent(UUID orderId, String productId, int quantity) {
        return new StockReservedEvent(
                UUID.randomUUID(),
                "StockReserved",
                1,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "user-123",
                productId,
                quantity,
                StockReservationStatus.RESERVED,
                "inventory-service",
                Instant.now()
        );
    }

    private void sendStockReservedEvent(StockReservedEvent event) throws Exception {
        var producerProps = KafkaTestUtils.producerProps(embeddedKafkaBroker);
        producerProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        producerProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        var producerFactory = new DefaultKafkaProducerFactory<String, String>(producerProps);

        try (var producer = producerFactory.createProducer()) {
            var record = new org.apache.kafka.clients.producer.ProducerRecord<>(
                    STOCK_RESERVED_TOPIC,
                    event.orderId().toString(),
                    objectMapper.writeValueAsString(event)
            );
            producer.send(record).get();
        }
    }

    private Consumer<String, String> createConsumer(String topic) {
        var consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker,
                "notification-service-test-group-" + UUID.randomUUID(),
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
        assertHeader(record, "source_service", SOURCE_SERVICE);
        assertHeader(record, "occurred_at", expectedOccurredAt.toString());
    }
}
