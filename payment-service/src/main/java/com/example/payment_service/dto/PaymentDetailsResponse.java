package com.example.payment_service.dto;

import com.example.payment_service.model.PaymentFailureReason;
import com.example.payment_service.model.PaymentStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentDetailsResponse {

    private UUID paymentId;
    private UUID orderId;
    private List<OrderItemResponse> items;
    private BigDecimal amount;
    private PaymentStatus status;
    private PaymentFailureReason failureReason;
    private Instant createdAt;
    private Instant processedAt;
}
