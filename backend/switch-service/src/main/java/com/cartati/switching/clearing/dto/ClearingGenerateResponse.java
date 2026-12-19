package com.cartati.switching.clearing.dto;

import java.time.Instant;
import java.time.LocalDate;

public record ClearingGenerateResponse(String fileId, LocalDate businessDate, Instant generatedAt,
                                       String currency, int count, long amountMinor) {}
