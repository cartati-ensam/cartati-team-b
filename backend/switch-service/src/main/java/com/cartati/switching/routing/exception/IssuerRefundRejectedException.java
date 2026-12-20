package com.cartati.switching.routing.exception;

import java.util.UUID;

/** A business Problem returned by issuer-service for the refund call. */
public final class IssuerRefundRejectedException extends RuntimeException {

    private final int status;
    private final String code;
    private final UUID transactionId;

    public IssuerRefundRejectedException(int status, String code, UUID transactionId, Throwable cause) {
        super("issuer-service rejected refund with " + code, cause);
        this.status = status;
        this.code = code;
        this.transactionId = transactionId;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
