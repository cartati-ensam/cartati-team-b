package com.cartati.switching.routing.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Refund request created by Team A's merchant module and kept unchanged end to end. */
public record RefundRequest(
        @NotNull UUID refundId,
        @NotNull UUID transactionId,
        @NotNull @Positive Long amountMinor,
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "must be 3 capital letters") String currency,
        @Size(max = 255) String reason,
        @NotNull Instant requestedAt) {
}
