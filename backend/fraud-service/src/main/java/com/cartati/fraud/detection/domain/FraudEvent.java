package com.cartati.fraud.detection.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "fraud_events")
public class FraudEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "pan_hash", nullable = false, updatable = false)
    private String panHash;

    @Column(name = "amount_cents", nullable = false, updatable = false)
    private long amountCents;

    @Column(nullable = false, updatable = false)
    private String country;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Decision decision;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private Reason reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FraudEvent() {}

    public FraudEvent(UUID transactionId, String panHash, long amountCents, String country,
                      Decision decision, Reason reason, Instant createdAt) {
        this.transactionId = transactionId;
        this.panHash = panHash;
        this.amountCents = amountCents;
        this.country = country;
        this.decision = decision;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public UUID getTransactionId() { return transactionId; }
    public String getPanHash() { return panHash; }
    public long getAmountCents() { return amountCents; }
    public String getCountry() { return country; }
    public Decision getDecision() { return decision; }
    public Reason getReason() { return reason; }
}
