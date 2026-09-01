package com.example.inventory_service.exception;

public class InventoryProcessingException extends RuntimeException {

    public InventoryProcessingException(String message, Throwable cause) {
        super(message, cause);
    }

    public InventoryProcessingException(String message) {
        super(message);
    }
}
