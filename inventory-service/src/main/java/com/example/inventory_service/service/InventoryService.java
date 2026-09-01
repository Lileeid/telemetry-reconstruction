package com.example.inventory_service.service;

import com.example.inventory_service.dto.PaymentCompletedEvent;

public interface InventoryService {

    void processPaymentCompleted(PaymentCompletedEvent event);
}
