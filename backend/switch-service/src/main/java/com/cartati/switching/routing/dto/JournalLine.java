package com.cartati.switching.routing.dto;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;

import java.time.Instant;
import java.util.UUID;

/** Safe, read-only representation of one switch transaction for the teacher page. */
public record JournalLine(
        UUID transactionId,
        String maskedPan,
        String merchantId,
        long amountMinor,
        String currency,
        TransactionStatus status,
        RefusalCode refusalCode,
        String fraudDecision,
        Integer issuerLatencyMs,
        boolean reversalSent,
        FaultType fault,
        Instant receivedAt) {
}
