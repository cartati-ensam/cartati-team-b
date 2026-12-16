package com.cartati.fraud.detection.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public record FraudEvaluationRequest(
    @NotNull UUID transactionId,
    @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String panHash,
    @NotNull @Min(1) Long amountMinor,
    @NotNull @Pattern(regexp = "^[A-Z]{3}$") String currency,
    @NotNull @Pattern(regexp = "^[A-Z]{2}$") String country) {}
