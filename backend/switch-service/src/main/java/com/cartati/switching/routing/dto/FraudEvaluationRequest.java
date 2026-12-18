package com.cartati.switching.routing.dto;

import java.util.UUID;

/** Request sent to fraud-service. The PAN is replaced by its keyed HMAC-SHA256 hash. */
public record FraudEvaluationRequest(
        UUID transactionId,
        String panHash,
        Long amountMinor,
        String currency,
        String country
) {
}
