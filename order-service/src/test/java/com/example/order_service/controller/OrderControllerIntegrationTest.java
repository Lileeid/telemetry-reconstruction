package com.example.order_service.controller;

import com.example.order_service.dto.CreateOrderResponse;
import com.example.order_service.dto.OrderCreatedEvent;
import com.example.order_service.model.OrderStatus;
import com.example.order_service.repository.OrderRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EmbeddedKafka(topics = "orders.created", partitions = 1)
@ActiveProfiles("test")
class OrderControllerIntegrationTest {

    private static final String ORDER_CREATED_TOPIC = "orders.created";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrderRepository orderRepository;

    private Consumer<String, String> consumer;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();

        var consumerProps = KafkaTestUtils.consumerProps(
                embeddedKafkaBroker,
                "order-service-test-group-" + UUID.randomUUID(),
                true
        );

        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");

        consumer = new DefaultKafkaConsumerFactory<String, String>(consumerProps)
                .createConsumer();
        consumer.subscribe(Collections.singletonList(ORDER_CREATED_TOPIC));
        consumer.poll(Duration.ofMillis(1000));
    }

    @AfterEach
    void tearDown() {
        if (consumer != null) {
            consumer.close();
        }
    }

    @Test
    void createOrder_shouldPersistOrderAndPublishOrderCreatedEvent() throws Exception {
        var requestBody = """
                {
                  "userId": "user-123",
                  "items": [
                    {"productId": "product-456", "quantity": 2}
                  ],
                  "amount": 99.90
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").isNotEmpty())
                .andExpect(jsonPath("$.eventId").isNotEmpty())
                .andExpect(jsonPath("$.transactionId").isNotEmpty())
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andReturn();

        String responseBody = result.getResponse().getContentAsString();
        var response = objectMapper.readValue(responseBody, CreateOrderResponse.class);

        assertThat(response.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(response.getEventId()).isNotNull();
        assertThat(response.getTransactionId()).isNotNull();
        assertThat(response.getCorrelationId()).isNotNull();
        assertThat(response.getCreatedAt()).isNotNull();

        assertThat(orderRepository.findById(response.getOrderId())).isPresent();
        var savedOrderOptional = orderRepository.findById(response.getOrderId());
        assertThat(savedOrderOptional).isPresent();
        var savedOrder = savedOrderOptional.get();
        assertThat(savedOrder.getUserId()).isEqualTo("user-123");
        assertThat(savedOrder.getItems()).hasSize(1);
        assertThat(savedOrder.getItems().get(0).getProductId()).isEqualTo("product-456");
        assertThat(savedOrder.getItems().get(0).getQuantity()).isEqualTo(2);
        assertThat(savedOrder.getAmount()).isEqualByComparingTo(new BigDecimal("99.90"));
        assertThat(savedOrder.getStatus()).isEqualTo(OrderStatus.CREATED);

        ConsumerRecord<String, String> record = pollSingleRecord(Duration.ofSeconds(10));
        assertThat(record).isNotNull();
        assertThat(record.topic()).isEqualTo(ORDER_CREATED_TOPIC);
        assertThat(record.key()).isEqualTo(response.getOrderId().toString());

        var event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);
        assertThat(event.eventType()).isEqualTo("OrderCreated");
        assertThat(event.eventVersion()).isEqualTo(2);
        assertThat(event.orderId()).isEqualTo(response.getOrderId());
        assertThat(event.userId()).isEqualTo("user-123");
        assertThat(event.items()).hasSize(1);
        assertThat(event.items().get(0).productId()).isEqualTo("product-456");
        assertThat(event.items().get(0).quantity()).isEqualTo(2);
        assertThat(event.amount()).isEqualByComparingTo(new BigDecimal("99.90"));
        assertThat(event.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(event.sourceService()).isEqualTo("order-service");
        assertThat(event.transactionId()).isEqualTo(response.getTransactionId());
        assertThat(event.correlationId()).isEqualTo(response.getCorrelationId());
        assertThat(event.causationId()).isNull();
        assertThat(event.eventId()).isEqualTo(response.getEventId());
        assertThat(event.occurredAt()).isNotNull();

        assertHeader(record, "event_id", event.eventId().toString());
        assertHeader(record, "event_type", "OrderCreated");
        assertHeader(record, "event_version", "2");
        assertHeader(record, "transaction_id", event.transactionId().toString());
        assertHeader(record, "correlation_id", event.correlationId().toString());
        assertHeader(record, "source_service", "order-service");
        assertHeader(record, "occurred_at", event.occurredAt().toString());
    }

    @Test
    void createOrder_withMultipleItems_shouldPersistAllItemsAndPublishOrderCreatedEventWithItemList() throws Exception {
        var requestBody = """
                {
                  "userId": "user-123",
                  "items": [
                    {"productId": "prod-001", "quantity": 1},
                    {"productId": "prod-002", "quantity": 3}
                  ],
                  "amount": 149.98
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andReturn();

        var response = objectMapper.readValue(
                result.getResponse().getContentAsString(), CreateOrderResponse.class);

        var savedOrder = orderRepository.findById(response.getOrderId()).orElseThrow();
        assertThat(savedOrder.getItems()).hasSize(2);
        assertThat(savedOrder.getItems().get(0).getProductId()).isEqualTo("prod-001");
        assertThat(savedOrder.getItems().get(0).getQuantity()).isEqualTo(1);
        assertThat(savedOrder.getItems().get(1).getProductId()).isEqualTo("prod-002");
        assertThat(savedOrder.getItems().get(1).getQuantity()).isEqualTo(3);

        ConsumerRecord<String, String> record = pollSingleRecord(Duration.ofSeconds(10));
        assertThat(record).isNotNull();
        var event = objectMapper.readValue(record.value(), OrderCreatedEvent.class);
        assertThat(event.eventVersion()).isEqualTo(2);
        assertThat(event.items()).hasSize(2);
        assertThat(event.items().get(0).productId()).isEqualTo("prod-001");
        assertThat(event.items().get(0).quantity()).isEqualTo(1);
        assertThat(event.items().get(1).productId()).isEqualTo("prod-002");
        assertThat(event.items().get(1).quantity()).isEqualTo(3);
    }

    @Test
    void createOrder_withInvalidRequest_shouldReturn400() throws Exception {
        var requestBody = """
                {
                  "userId": "",
                  "items": [],
                  "amount": -10
                }
                """;

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());

        assertThat(orderRepository.count()).isEqualTo(0);

        ConsumerRecord<String, String> record = pollSingleRecord(Duration.ofSeconds(3));
        assertThat(record).isNull();
    }

    @Test
    void getOrderById_shouldReturn200() throws Exception {
        var requestBody = """
                {
                  "userId": "user-123",
                  "items": [
                    {"productId": "product-456", "quantity": 2}
                  ],
                  "amount": 99.90
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody))
                .andExpect(status().isCreated())
                .andReturn();

        var response = objectMapper.readValue(
                result.getResponse().getContentAsString(), CreateOrderResponse.class);

        mockMvc.perform(get("/api/orders/" + response.getOrderId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(response.getOrderId().toString()))
                .andExpect(jsonPath("$.userId").value("user-123"))
                .andExpect(jsonPath("$.items[0].productId").value("product-456"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.amount").value(99.90))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());
    }

    @Test
    void getOrderById_withMissingOrder_shouldReturn404() throws Exception {
        UUID randomId = UUID.randomUUID();

        mockMvc.perform(get("/api/orders/" + randomId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Order not found"));
    }

    private ConsumerRecord<String, String> pollSingleRecord(Duration timeout) {
        var deadline = System.currentTimeMillis() + timeout.toMillis();

        while (System.currentTimeMillis() < deadline) {
            var records = consumer.poll(Duration.ofMillis(500));
            if (!records.isEmpty()) {
                return records.iterator().next();
            }
        }

        return null;
    }

    private void assertHeader(ConsumerRecord<String, String> record, String headerName, String expectedValue) {
        Header header = record.headers().lastHeader(headerName);
        assertThat(header).isNotNull();
        assertThat(new String(header.value(), StandardCharsets.UTF_8)).isEqualTo(expectedValue);
    }
}
