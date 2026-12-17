package com.cartati.switching.routing.dto;

import java.util.UUID;

/** Response returned by fraud-service's detection module. */
public record FraudEvaluationResponse(
        UUID transactionId,
        String decision,
        String reason
) {
}
