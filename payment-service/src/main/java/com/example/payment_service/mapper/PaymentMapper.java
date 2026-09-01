package com.example.payment_service.mapper;

import com.example.payment_service.dto.PaymentCompletedEvent;
import com.example.payment_service.dto.PaymentDetailsResponse;
import com.example.payment_service.dto.PaymentFailedEvent;
import com.example.payment_service.model.Payment;
import com.example.payment_service.model.PaymentFailureReason;
import com.example.payment_service.model.PaymentStatus;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.UUID;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface PaymentMapper {

    @Mapping(target = "paymentId", source = "payment.id")
    @Mapping(target = "orderId", source = "payment.orderId")
    @Mapping(target = "items", source = "payment.items")
    @Mapping(target = "amount", source = "payment.amount")
    @Mapping(target = "status", source = "payment.status")
    @Mapping(target = "failureReason", source = "payment.failureReason")
    @Mapping(target = "createdAt", source = "payment.createdAt")
    @Mapping(target = "processedAt", source = "payment.processedAt")
    PaymentDetailsResponse toDetailsResponse(Payment payment);

    @Mapping(target = "eventType", constant = "PaymentCompleted")
    @Mapping(target = "eventVersion", constant = "2")
    @Mapping(target = "sourceService", constant = "payment-service")
    @Mapping(target = "paymentId", source = "payment.id")
    @Mapping(target = "orderId", source = "payment.orderId")
    @Mapping(target = "userId", source = "payment.userId")
    @Mapping(target = "items", source = "payment.items")
    @Mapping(target = "amount", source = "payment.amount")
    @Mapping(target = "status", source = "payment.status")
    PaymentCompletedEvent toCompletedEvent(Payment payment, UUID eventId, UUID transactionId,
                                           UUID correlationId, UUID causationId, Instant occurredAt);

    @Mapping(target = "eventType", constant = "PaymentFailed")
    @Mapping(target = "eventVersion", constant = "1")
    @Mapping(target = "sourceService", constant = "payment-service")
    @Mapping(target = "paymentId", source = "payment.id")
    @Mapping(target = "orderId", source = "payment.orderId")
    @Mapping(target = "amount", source = "payment.amount")
    @Mapping(target = "status", source = "payment.status")
    @Mapping(target = "failureReason", source = "failureReason")
    PaymentFailedEvent toFailedEvent(Payment payment, UUID eventId, UUID transactionId,
                                     UUID correlationId, UUID causationId, Instant occurredAt,
                                     PaymentFailureReason failureReason);
}
