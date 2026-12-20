package com.cartati.switching.routing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "switch_refunds")
public class SwitchRefundEntity {

    @Id
    @Column(name = "refund_id", nullable = false, updatable = false)
    private UUID refundId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "issuer_id", nullable = false, updatable = false)
    private UUID issuerId;

    @Column(name = "amount_cents", nullable = false)
    private long amountMinor;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private RefundStatus status;

    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SwitchRefundEntity() {
        // Required by JPA.
    }

    public SwitchRefundEntity(UUID refundId, UUID transactionId, UUID issuerId,
                              long amountMinor, RefundStatus status,
                              String requestFingerprint, Instant createdAt) {
        this.refundId = refundId;
        this.transactionId = transactionId;
        this.issuerId = issuerId;
        this.amountMinor = amountMinor;
        this.status = status;
        this.requestFingerprint = requestFingerprint;
        this.createdAt = createdAt;
    }

    public UUID getRefundId() {
        return refundId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getIssuerId() {
        return issuerId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public void setStatus(RefundStatus status) {
        this.status = status;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
