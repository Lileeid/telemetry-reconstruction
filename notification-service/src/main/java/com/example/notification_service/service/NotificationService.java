package com.example.notification_service.service;

import com.example.notification_service.dto.StockReservedEvent;

public interface NotificationService {

    void processStockReserved(StockReservedEvent event);
}
