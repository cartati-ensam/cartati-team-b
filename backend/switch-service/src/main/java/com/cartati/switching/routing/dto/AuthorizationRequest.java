package com.cartati.switching.routing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.UUID;

/**
 * Public request from acquirer-service and internal request sent to issuer-service.
 * PAN, CVV and OTP are deliberately never included in the safe toString output.
 */
public record AuthorizationRequest(
        @NotNull UUID transactionId,
        @NotNull @Positive Long amountMinor,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
        @NotBlank @Pattern(regexp = "^[0-9]{13,19}$") String pan,
        @NotBlank @Pattern(regexp = "^(0[1-9]|1[0-2])/[0-9]{2}$") String expiry,
        @Pattern(regexp = "^[0-9]{3}$") String cvv,
        @Pattern(regexp = "^[0-9]{6}$") String otp,
        Channel channel,
        @NotBlank String merchantId,
        @Pattern(regexp = "^[A-Z]{2}$") String merchantCountry,
        @NotNull Instant requestedAt
) {

    public enum Channel { ECOMMERCE, TERMINAL, WALLET_QR }

    @Override
    public String toString() {
        return "AuthorizationRequest[transactionId=" + transactionId
                + ", amountMinor=" + amountMinor
                + ", currency=" + currency
                + ", channel=" + channel
                + ", merchantId=" + merchantId
                + ", merchantCountry=" + merchantCountry
                + ", requestedAt=" + requestedAt + "]";
    }
}
