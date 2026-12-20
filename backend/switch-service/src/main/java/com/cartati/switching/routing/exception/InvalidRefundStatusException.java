package com.cartati.switching.routing.exception;

import com.cartati.common.status.TransactionStatus;

import java.util.UUID;

/** A refund is allowed only while the payment is CAPTUREE. */
public final class InvalidRefundStatusException extends RuntimeException {

    private final UUID transactionId;
    private final TransactionStatus currentStatus;

    public InvalidRefundStatusException(UUID transactionId, TransactionStatus currentStatus) {
        super("Cannot refund transaction " + transactionId + " from status " + currentStatus);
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
