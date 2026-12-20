package com.cartati.switching.clearing.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

public record ClearingFile(String fileId, LocalDate businessDate, Instant generatedAt, String currency,
                           List<Line> transactions, Totals totals) {

    public record Line(UUID transactionId, UUID operationId, String type, String maskedPan,
                       long amountMinor, String acquirerId, String issuerId) {}

    public record Totals(int count, long amountMinor) {}

    /** CLR-YYYYMMDD : calculé depuis la date, jamais stocké. */
    public static String fileIdFor(LocalDate date) {
        return "CLR-" + date.format(DateTimeFormatter.BASIC_ISO_DATE);
    }
}
