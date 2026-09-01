package com.example.inventory_service.service;

import com.example.inventory_service.dto.OrderItem;
import com.example.inventory_service.dto.PaymentCompletedEvent;
import com.example.inventory_service.dto.PaymentStatus;
import com.example.inventory_service.dto.StockFailedEvent;
import com.example.inventory_service.dto.StockReservedEvent;
import com.example.inventory_service.exception.InventoryProcessingException;
import com.example.inventory_service.mapper.InventoryMapper;
import com.example.inventory_service.model.InventoryItem;
import com.example.inventory_service.model.StockFailureReason;
import com.example.inventory_service.model.StockReservation;
import com.example.inventory_service.model.StockReservationStatus;
import com.example.inventory_service.producer.InventoryEventProducer;
import com.example.inventory_service.repository.InventoryItemRepository;
import com.example.inventory_service.repository.StockReservationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryService {

    private static final String PAYMENT_COMPLETED_EVENT_TYPE = "PaymentCompleted";

    private final InventoryItemRepository inventoryItemRepository;
    private final StockReservationRepository stockReservationRepository;
    private final InventoryMapper inventoryMapper;
    private final InventoryEventProducer inventoryEventProducer;

    @Override
    @Transactional
    public void processPaymentCompleted(PaymentCompletedEvent event) {
        validateEvent(event);

        log.info("PaymentCompleted event received for inventory processing: eventId={}, orderId={}, paymentId={}, itemCount={}, transactionId={}, correlationId={}, causationId={}",
                event.eventId(), event.orderId(), event.paymentId(), event.items().size(),
                event.transactionId(), event.correlationId(), event.causationId());

        if (stockReservationRepository.existsByOrderId(event.orderId())) {
            log.warn("Reservation already exists, skipping duplicate PaymentCompleted event: orderId={}, paymentId={}, eventId={}, transactionId={}, correlationId={}",
                    event.orderId(), event.paymentId(), event.eventId(), event.transactionId(), event.correlationId());
            return;
        }

        for (OrderItem item : event.items()) {
            processItem(event, item);
        }
    }

    private void processItem(PaymentCompletedEvent event, OrderItem item) {
        Optional<InventoryItem> itemOpt = inventoryItemRepository.findByProductIdForUpdate(item.productId());

        if (itemOpt.isEmpty()) {
            failReservation(event, item, StockFailureReason.PRODUCT_NOT_FOUND);
            return;
        }

        InventoryItem inventoryItem = itemOpt.get();

        if (inventoryItem.getAvailableQuantity() < item.quantity()) {
            failReservation(event, item, StockFailureReason.INSUFFICIENT_STOCK);
            return;
        }

        reserveStock(inventoryItem, item.quantity());

        StockReservation reservation = buildReservedReservation(event, item);
        stockReservationRepository.save(reservation);

        StockReservedEvent reservedEvent = inventoryMapper.toReservedEvent(
                reservation,
                UUID.randomUUID(),
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                reservation.getProcessedAt()
        );

        inventoryEventProducer.publishStockReserved(reservedEvent);

        log.info("Stock reserved: reservationId={}, orderId={}, productId={}, quantity={}, transactionId={}, correlationId={}, causationId={}",
                reservation.getId(), event.orderId(), item.productId(), item.quantity(),
                event.transactionId(), event.correlationId(), event.eventId());
    }

    private void failReservation(PaymentCompletedEvent event, OrderItem item, StockFailureReason reason) {
        StockReservation reservation = buildFailedReservation(event, item, reason);
        stockReservationRepository.save(reservation);

        StockFailedEvent failedEvent = inventoryMapper.toFailedEvent(
                reservation,
                UUID.randomUUID(),
                event.transactionId(),
                event.correlationId(),
                event.eventId(),
                reservation.getProcessedAt(),
                reason
        );

        inventoryEventProducer.publishStockFailed(failedEvent);

        log.info("Stock failed: reservationId={}, orderId={}, productId={}, quantity={}, reason={}, transactionId={}, correlationId={}, causationId={}",
                reservation.getId(), event.orderId(), item.productId(), item.quantity(),
                reason, event.transactionId(), event.correlationId(), event.eventId());
    }

    private void reserveStock(InventoryItem item, int quantity) {
        item.setAvailableQuantity(item.getAvailableQuantity() - quantity);
        item.setReservedQuantity(item.getReservedQuantity() + quantity);
        item.setUpdatedAt(Instant.now());
    }

    private StockReservation buildReservedReservation(PaymentCompletedEvent event, OrderItem item) {
        Instant now = Instant.now();

        return StockReservation.builder()
                .id(UUID.randomUUID())
                .orderId(event.orderId())
                .paymentId(event.paymentId())
                .userId(event.userId())
                .productId(item.productId())
                .quantity(item.quantity())
                .status(StockReservationStatus.RESERVED)
                .createdAt(now)
                .processedAt(now)
                .build();
    }

    private void validateEvent(PaymentCompletedEvent event) {
        if (!PAYMENT_COMPLETED_EVENT_TYPE.equals(event.eventType())) {
            throw new InventoryProcessingException("Unsupported event type: " + event.eventType());
        }

        if (event.status() != PaymentStatus.COMPLETED) {
            throw new InventoryProcessingException("Unsupported payment status: " + event.status());
        }

        if (event.items() == null || event.items().isEmpty()) {
            throw new InventoryProcessingException("items must not be empty");
        }

        for (OrderItem item : event.items()) {
            if (item.productId() == null || item.productId().isBlank()) {
                throw new InventoryProcessingException("productId is required");
            }

            if (item.quantity() == null || item.quantity() <= 0) {
                throw new InventoryProcessingException("quantity must be positive");
            }
        }
    }

    private StockReservation buildFailedReservation(PaymentCompletedEvent event, OrderItem item, StockFailureReason reason) {
        Instant now = Instant.now();
        return StockReservation.builder()
                .id(UUID.randomUUID())
                .orderId(event.orderId())
                .paymentId(event.paymentId())
                .userId(event.userId())
                .productId(item.productId())
                .quantity(item.quantity())
                .status(StockReservationStatus.FAILED)
                .failureReason(reason)
                .createdAt(now)
                .processedAt(now)
                .build();
    }
}
