package com.example.payment_service.service;

import com.example.payment_service.dto.OrderCreatedEvent;
import com.example.payment_service.dto.OrderItem;
import com.example.payment_service.dto.PaymentCompletedEvent;
import com.example.payment_service.dto.PaymentFailedEvent;
import com.example.payment_service.exception.PaymentProcessingException;
import com.example.payment_service.mapper.PaymentMapper;
import com.example.payment_service.model.Payment;
import com.example.payment_service.model.PaymentFailureReason;
import com.example.payment_service.model.PaymentLineItem;
import com.example.payment_service.model.PaymentStatus;
import com.example.payment_service.producer.PaymentEventProducer;
import com.example.payment_service.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final PaymentEventProducer paymentEventProducer;

    @Value("${payment.simulation.mode:success}")
    private String simulationMode;

    @Override
    @Transactional
    public void processOrderCreated(OrderCreatedEvent event) {
        log.info("OrderCreated event received for payment processing: eventId={}, orderId={}, transactionId={}, correlationId={}",
                event.eventId(), event.orderId(), event.transactionId(), event.correlationId());

        if (paymentRepository.existsByOrderId(event.orderId())) {
            log.warn("Payment already exists, skipping duplicate OrderCreated event: orderId={}, eventId={}, transactionId={}, correlationId={}",
                    event.orderId(), event.eventId(), event.transactionId(), event.correlationId());
            return;
        }

        UUID paymentId = UUID.randomUUID();
        Instant createdAt = Instant.now();

        Payment payment = Payment.builder()
                .id(paymentId)
                .orderId(event.orderId())
                .userId(event.userId())
                .items(mapToPaymentLineItems(event.items()))
                .amount(event.amount())
                .status(PaymentStatus.PENDING)
                .createdAt(createdAt)
                .build();

        PaymentFailureReason failureReason = processPayment(payment, event);

        paymentRepository.save(payment);

        publishPaymentResult(payment, event, failureReason);
    }

    private List<PaymentLineItem> mapToPaymentLineItems(List<OrderItem> items) {
        return items.stream()
                .map(item -> PaymentLineItem.builder()
                        .productId(item.productId())
                        .quantity(item.quantity())
                        .build())
                .toList();
    }

    private PaymentFailureReason processPayment(Payment payment, OrderCreatedEvent event) {
        try {
            return switch (simulationMode.toLowerCase()) {
                case "success" -> {
                    Instant processedAt = Instant.now();
                    payment.setStatus(PaymentStatus.COMPLETED);
                    payment.setProcessedAt(processedAt);

                    log.info("Payment completed: paymentId={}, orderId={}, amount={}, transactionId={}, correlationId={}",
                            payment.getId(), payment.getOrderId(), payment.getAmount(),
                            event.transactionId(), event.correlationId());

                    yield null;
                }
                case "failure" -> {
                    Instant processedAt = Instant.now();
                    payment.setStatus(PaymentStatus.FAILED);
                    payment.setFailureReason(PaymentFailureReason.PAYMENT_DECLINED);
                    payment.setProcessedAt(processedAt);

                    log.info("Payment failed: paymentId={}, orderId={}, reason={}, transactionId={}, correlationId={}",
                            payment.getId(), payment.getOrderId(), PaymentFailureReason.PAYMENT_DECLINED,
                            event.transactionId(), event.correlationId());

                    yield PaymentFailureReason.PAYMENT_DECLINED;
                }
                case "timeout" -> {
                    Thread.sleep(1500);

                    Instant processedAt = Instant.now();
                    payment.setStatus(PaymentStatus.FAILED);
                    payment.setFailureReason(PaymentFailureReason.PAYMENT_TIMEOUT);
                    payment.setProcessedAt(processedAt);

                    log.info("Payment failed: paymentId={}, orderId={}, reason={}, transactionId={}, correlationId={}",
                            payment.getId(), payment.getOrderId(), PaymentFailureReason.PAYMENT_TIMEOUT,
                            event.transactionId(), event.correlationId());

                    yield PaymentFailureReason.PAYMENT_TIMEOUT;
                }
                default -> throw new PaymentProcessingException("Unsupported payment simulation mode: " + simulationMode);
            };
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();

            Instant processedAt = Instant.now();
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason(PaymentFailureReason.INTERNAL_ERROR);
            payment.setProcessedAt(processedAt);

            log.error("Payment processing interrupted: paymentId={}, orderId={}, transactionId={}, correlationId={}",
                    payment.getId(), payment.getOrderId(), event.transactionId(), event.correlationId(), ex);

            return PaymentFailureReason.INTERNAL_ERROR;
        }
    }

    private void publishPaymentResult(Payment payment, OrderCreatedEvent orderCreatedEvent,
                                      PaymentFailureReason failureReason) {
        UUID outputEventId = UUID.randomUUID();
        Instant occurredAt = payment.getProcessedAt();

        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            PaymentCompletedEvent completedEvent = paymentMapper.toCompletedEvent(
                    payment,
                    outputEventId,
                    orderCreatedEvent.transactionId(),
                    orderCreatedEvent.correlationId(),
                    orderCreatedEvent.eventId(),
                    occurredAt
            );

            paymentEventProducer.publishPaymentCompleted(completedEvent);
            return;
        }

        PaymentFailedEvent failedEvent = paymentMapper.toFailedEvent(
                payment,
                outputEventId,
                orderCreatedEvent.transactionId(),
                orderCreatedEvent.correlationId(),
                orderCreatedEvent.eventId(),
                occurredAt,
                failureReason
        );

        paymentEventProducer.publishPaymentFailed(failedEvent);
    }
}
