package com.example.inventory_service.mapper;

import com.example.inventory_service.dto.InventoryItemResponse;
import com.example.inventory_service.dto.StockFailedEvent;
import com.example.inventory_service.dto.StockReservedEvent;
import com.example.inventory_service.dto.StockReservationResponse;
import com.example.inventory_service.model.InventoryItem;
import com.example.inventory_service.model.StockFailureReason;
import com.example.inventory_service.model.StockReservation;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.UUID;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface InventoryMapper {

    @Mapping(target = "productId", source = "item.productId")
    @Mapping(target = "availableQuantity", source = "item.availableQuantity")
    @Mapping(target = "reservedQuantity", source = "item.reservedQuantity")
    @Mapping(target = "updatedAt", source = "item.updatedAt")
    InventoryItemResponse toItemResponse(InventoryItem item);

    @Mapping(target = "id", source = "reservation.id")
    @Mapping(target = "orderId", source = "reservation.orderId")
    @Mapping(target = "paymentId", source = "reservation.paymentId")
    @Mapping(target = "userId", source = "reservation.userId")
    @Mapping(target = "productId", source = "reservation.productId")
    @Mapping(target = "quantity", source = "reservation.quantity")
    @Mapping(target = "status", source = "reservation.status")
    @Mapping(target = "failureReason", source = "reservation.failureReason")
    @Mapping(target = "createdAt", source = "reservation.createdAt")
    @Mapping(target = "processedAt", source = "reservation.processedAt")
    StockReservationResponse toReservationResponse(StockReservation reservation);

    @Mapping(target = "eventType", constant = "StockReserved")
    @Mapping(target = "eventVersion", constant = "1")
    @Mapping(target = "eventId", source = "eventId")
    @Mapping(target = "transactionId", source = "transactionId")
    @Mapping(target = "correlationId", source = "correlationId")
    @Mapping(target = "causationId", source = "causationId")
    @Mapping(target = "reservationId", source = "reservation.id")
    @Mapping(target = "orderId", source = "reservation.orderId")
    @Mapping(target = "paymentId", source = "reservation.paymentId")
    @Mapping(target = "userId", source = "reservation.userId")
    @Mapping(target = "productId", source = "reservation.productId")
    @Mapping(target = "quantity", source = "reservation.quantity")
    @Mapping(target = "status", constant = "RESERVED")
    @Mapping(target = "sourceService", constant = "inventory-service")
    @Mapping(target = "occurredAt", source = "occurredAt")
    StockReservedEvent toReservedEvent(StockReservation reservation, UUID eventId, UUID transactionId,
                                       UUID correlationId, UUID causationId, Instant occurredAt);

    @Mapping(target = "eventType", constant = "StockFailed")
    @Mapping(target = "eventVersion", constant = "1")
    @Mapping(target = "eventId", source = "eventId")
    @Mapping(target = "transactionId", source = "transactionId")
    @Mapping(target = "correlationId", source = "correlationId")
    @Mapping(target = "causationId", source = "causationId")
    @Mapping(target = "reservationId", source = "reservation.id")
    @Mapping(target = "orderId", source = "reservation.orderId")
    @Mapping(target = "paymentId", source = "reservation.paymentId")
    @Mapping(target = "userId", source = "reservation.userId")
    @Mapping(target = "productId", source = "reservation.productId")
    @Mapping(target = "quantity", source = "reservation.quantity")
    @Mapping(target = "status", constant = "FAILED")
    @Mapping(target = "failureReason", source = "failureReason")
    @Mapping(target = "sourceService", constant = "inventory-service")
    @Mapping(target = "occurredAt", source = "occurredAt")
    StockFailedEvent toFailedEvent(StockReservation reservation, UUID eventId, UUID transactionId,
                                   UUID correlationId, UUID causationId, Instant occurredAt,
                                   StockFailureReason failureReason);
}
