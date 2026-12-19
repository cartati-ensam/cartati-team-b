package com.cartati.switching.clearing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "clearing_batches")
public class ClearingBatch {

    @Id
    private UUID id;

    @Column(name = "clearing_date", nullable = false, updatable = false)
    private LocalDate clearingDate;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 3, nullable = false, updatable = false)
    private String currency;

    @Column(nullable = false)
    private String status;

    @Column(name = "tx_count", nullable = false)
    private int txCount;

    @Column(name = "total_cents", nullable = false)
    private long totalCents;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ClearingBatch() {}

    public ClearingBatch(UUID id, LocalDate clearingDate, String currency, int txCount, long totalCents, Instant createdAt) {
        this.id = id;
        this.clearingDate = clearingDate;
        this.currency = currency;
        this.status = "READY";
        this.txCount = txCount;
        this.totalCents = totalCents;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public LocalDate getClearingDate() { return clearingDate; }
    public String getCurrency() { return currency; }
    public int getTxCount() { return txCount; }
    public long getTotalCents() { return totalCents; }
    public Instant getCreatedAt() { return createdAt; }
}
