package com.example.payment_service.service;

import com.example.payment_service.dto.OrderCreatedEvent;

public interface PaymentService {

    void processOrderCreated(OrderCreatedEvent event);
}
