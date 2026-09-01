package com.example.order_service.mapper;

import com.example.order_service.dto.CreateOrderResponse;
import com.example.order_service.dto.OrderCreatedEvent;
import com.example.order_service.dto.OrderDetailsResponse;
import com.example.order_service.dto.OrderRequest;
import com.example.order_service.model.Order;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.UUID;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface OrderMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    Order toEntity(OrderRequest request);

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "status", source = "order.status")
    @Mapping(target = "createdAt", source = "order.createdAt")
    CreateOrderResponse toCreateResponse(Order order);

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "userId", source = "order.userId")
    @Mapping(target = "items", source = "order.items")
    @Mapping(target = "amount", source = "order.amount")
    @Mapping(target = "status", source = "order.status")
    @Mapping(target = "createdAt", source = "order.createdAt")
    @Mapping(target = "updatedAt", source = "order.updatedAt")
    OrderDetailsResponse toDetailsResponse(Order order);

    @Mapping(target = "eventType", constant = "OrderCreated")
    @Mapping(target = "eventVersion", constant = "2")
    @Mapping(target = "sourceService", constant = "order-service")
    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "userId", source = "order.userId")
    @Mapping(target = "items", source = "order.items")
    @Mapping(target = "amount", source = "order.amount")
    @Mapping(target = "status", source = "order.status")
    OrderCreatedEvent toCreatedEvent(Order order, UUID eventId, UUID transactionId, UUID correlationId, UUID causationId, Instant occurredAt);
}
