package com.example.inventory_service.exception;

public class StockReservationNotFoundException extends RuntimeException {

    public StockReservationNotFoundException(String message) {
        super(message);
    }
}
