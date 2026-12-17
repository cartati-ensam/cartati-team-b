package com.cartati.switching.routing.dto;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/** Response exposed by switch-service on the public acquirer-switch contract. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthorizationResponse(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        String authorizationCode,
        String maskedPan,
        Instant respondedAt
) {
}
