package com.cartati.switching.routing.exception;

import java.util.UUID;

/** Same transactionId was received with different business data. */
public class IdempotencyConflictException extends RuntimeException {

    private final UUID transactionId;

    public IdempotencyConflictException(UUID transactionId) {
        super("transactionId already exists with different business data: " + transactionId);
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
