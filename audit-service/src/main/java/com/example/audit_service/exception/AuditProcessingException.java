package com.example.audit_service.exception;

public class AuditProcessingException extends RuntimeException {

    public AuditProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}
