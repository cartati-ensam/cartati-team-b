package com.cartati.switching.routing.exception;

import java.util.UUID;

/** The successful refunds would exceed the captured amount. */
public final class RefundExceedsPaymentException extends RuntimeException {

    private final UUID transactionId;

    public RefundExceedsPaymentException(UUID transactionId) {
        super("Refund amount exceeds captured amount for transaction " + transactionId);
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
