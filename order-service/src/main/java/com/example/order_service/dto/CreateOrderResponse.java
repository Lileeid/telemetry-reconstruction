package com.example.order_service.dto;

import com.example.order_service.model.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateOrderResponse {

    private UUID orderId;
    private OrderStatus status;
    private Instant createdAt;
    private UUID eventId;
    private UUID transactionId;
    private UUID correlationId;
}
