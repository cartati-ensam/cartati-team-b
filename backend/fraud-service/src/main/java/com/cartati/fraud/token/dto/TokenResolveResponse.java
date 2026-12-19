package com.cartati.fraud.token.dto;

import java.util.UUID;

public record TokenResolveResponse(UUID transactionId, String pan, String issuerId) {

    @Override public String toString() {
        return "TokenResolveResponse[transactionId=" + transactionId + ", pan=****, issuerId=" + issuerId + "]";
    }
}
