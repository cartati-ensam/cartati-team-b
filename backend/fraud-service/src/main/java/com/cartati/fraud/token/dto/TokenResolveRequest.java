package com.cartati.fraud.token.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;

public record TokenResolveRequest(
    @NotNull UUID transactionId,
    @NotBlank @Size(max = 64) String token,
    @NotBlank @Size(max = 64) String nonce,
    @NotBlank @Size(max = 128) String cryptogram) {}
