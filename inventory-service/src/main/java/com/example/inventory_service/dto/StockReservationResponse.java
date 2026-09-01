package com.example.inventory_service.dto;

import com.example.inventory_service.model.StockFailureReason;
import com.example.inventory_service.model.StockReservationStatus;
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
public class StockReservationResponse {

    private UUID id;
    private UUID orderId;
    private UUID paymentId;
    private String userId;
    private String productId;
    private Integer quantity;
    private StockReservationStatus status;
    private StockFailureReason failureReason;
    private Instant createdAt;
    private Instant processedAt;
}
