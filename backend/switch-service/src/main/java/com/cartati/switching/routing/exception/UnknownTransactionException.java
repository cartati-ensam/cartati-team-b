package com.cartati.switching.routing.exception;

import java.util.UUID;

public final class UnknownTransactionException extends RuntimeException {

    private final UUID transactionId;

    public UnknownTransactionException(UUID transactionId) {
        super("Unknown transactionId: " + transactionId);
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
