package com.cartati.switching.routing.dto;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/** Response exposed by switch-service to acquirer-service. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RefundResponse(
        UUID refundId,
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        Instant respondedAt) {
}
