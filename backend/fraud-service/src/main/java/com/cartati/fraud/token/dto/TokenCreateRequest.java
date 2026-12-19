package com.cartati.fraud.token.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public record TokenCreateRequest(
    @NotNull UUID cardId,
    @NotNull @Pattern(regexp = "^[0-9]{13,19}$") String pan,
    @NotBlank @Size(max = 64) String issuerId,
    @NotBlank @Size(max = 128) String deviceId) {

    @Override public String toString() {
        return "TokenCreateRequest[cardId=" + cardId + ", pan=****, issuerId=" + issuerId + "]";
    }
}
