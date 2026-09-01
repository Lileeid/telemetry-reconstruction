package com.example.order_service.service;

import com.example.order_service.dto.CreateOrderResponse;
import com.example.order_service.dto.OrderCreatedEvent;
import com.example.order_service.dto.OrderDetailsResponse;
import com.example.order_service.dto.OrderRequest;
import com.example.order_service.exception.OrderNotFoundException;
import com.example.order_service.mapper.OrderMapper;
import com.example.order_service.model.Order;
import com.example.order_service.model.OrderStatus;
import com.example.order_service.outbox.OutboxEvent;
import com.example.order_service.outbox.OutboxEventCreated;
import com.example.order_service.outbox.OutboxEventRepository;
import com.example.order_service.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final String ORDER_CREATED_TOPIC = "orders.created";

    private final OutboxEventRepository outboxEventRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final OrderMapper orderMapper;
    private final ObjectMapper objectMapper;
    private final OrderRepository orderRepository;

    @Override
    @Transactional
    public CreateOrderResponse createOrder(OrderRequest request) {
        UUID transactionId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID causationId = null;
        Instant now = Instant.now();

        MDC.put("eventId", eventId.toString());
        MDC.put("transactionId", transactionId.toString());
        MDC.put("correlationId", correlationId.toString());
        try {
            log.info("Received order creation request: userId={}, itemCount={}, amount={}, correlationId={}",
                    request.getUserId(), request.getItems().size(), request.getAmount(), correlationId);

            Order order = orderMapper.toEntity(request);
            order.setId(UUID.randomUUID());
            order.setStatus(OrderStatus.CREATED);
            order.setCreatedAt(now);
            order.setUpdatedAt(now);

            orderRepository.save(order);

            log.info("Order created and persisted: orderId={}, status={}, userId={}, itemCount={}, correlationId={}",
                    order.getId(), order.getStatus(), order.getUserId(), order.getItems().size(), correlationId);

            OrderCreatedEvent event = orderMapper.toCreatedEvent(
                    order,
                    eventId,
                    transactionId,
                    correlationId,
                    causationId,
                    now
            );

            publishOrderCreatedEvent(event);

            return CreateOrderResponse.builder()
                    .orderId(order.getId())
                    .status(order.getStatus())
                    .createdAt(order.getCreatedAt())
                    .eventId(eventId)
                    .transactionId(transactionId)
                    .correlationId(correlationId)
                    .build();
        } finally {
            MDC.clear();
        }
    }

    private void publishOrderCreatedEvent(OrderCreatedEvent event) {
        String payload = objectMapper.writeValueAsString(event);

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .topic(ORDER_CREATED_TOPIC)
                .kafkaKey(event.orderId().toString())
                .eventId(event.eventId())
                .eventType(event.eventType())
                .eventVersion(event.eventVersion())
                .transactionId(event.transactionId())
                .correlationId(event.correlationId())
                .causationId(event.causationId())
                .sourceService(event.sourceService())
                .occurredAt(event.occurredAt().toString())
                .payload(payload)
                .createdAt(Instant.now())
                .build();

        outboxEventRepository.save(outboxEvent);
        applicationEventPublisher.publishEvent(new OutboxEventCreated(outboxEvent));

        log.info("OrderCreated event queued for publishing: eventId={}, orderId={}, topic={}, correlationId={}",
                event.eventId(), event.orderId(), ORDER_CREATED_TOPIC, event.correlationId());
    }

    @Override
    public OrderDetailsResponse getOrderById(UUID id) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new OrderNotFoundException("Order not found"));

        return orderMapper.toDetailsResponse(order);
    }
}
