package com.cartati.switching.routing.exception;

import com.cartati.common.status.TransactionStatus;

import java.util.UUID;

public final class InvalidStatusTransitionException extends RuntimeException {

    private final UUID transactionId;
    private final TransactionStatus currentStatus;

    public InvalidStatusTransitionException(UUID transactionId, TransactionStatus currentStatus) {
        super("Invalid status transition for transaction " + transactionId + " from status " + currentStatus);
        this.transactionId = transactionId;
        this.currentStatus = currentStatus;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public TransactionStatus getCurrentStatus() {
        return currentStatus;
    }
}
