package com.cartati.fraud.detection.exception;
import java.util.UUID;
public class IdempotencyConflictException extends RuntimeException {
    public IdempotencyConflictException(UUID id) {
        super("transactionId " + id + " already evaluated with other data");
    }
}
