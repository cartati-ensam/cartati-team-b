package com.cartati.switching.routing.dto;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;

import java.time.Instant;
import java.util.UUID;

/** Response received from issuer-service, including the issuer contract's amountMinor field. */
public record IssuerRefundResponse(
        UUID refundId,
        UUID transactionId,
        TransactionStatus status,
        Long amountMinor,
        RefusalCode refusalCode,
        Instant respondedAt) {
}
