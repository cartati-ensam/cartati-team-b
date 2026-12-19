package com.cartati.fraud.token.dto;

import java.time.Instant;

public record TokenCreateResponse(String token, Instant expiresAt) {}
