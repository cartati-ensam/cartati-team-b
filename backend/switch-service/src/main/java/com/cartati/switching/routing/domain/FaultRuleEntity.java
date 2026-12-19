package com.cartati.switching.routing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A versioned fault-mode change stored in the existing fault_rules table. */
@Entity
@Table(name = "fault_rules")
public class FaultRuleEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "mode", nullable = false, length = 20)
    private FaultRuleMode mode;

    @Column(name = "issuer_id")
    private UUID issuerId;

    @Column(name = "delay_ms", nullable = false)
    private int delayMs;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "activated_by", nullable = false)
    private UUID activatedBy;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FaultRuleEntity() {
        // Required by JPA.
    }

    public FaultRuleEntity(UUID id, FaultRuleMode mode, UUID issuerId, int delayMs,
                           boolean enabled, UUID activatedBy, Instant expiresAt,
                           Instant createdAt) {
        this.id = id;
        this.mode = mode;
        this.issuerId = issuerId;
        this.delayMs = delayMs;
        this.enabled = enabled;
        this.activatedBy = activatedBy;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public FaultRuleMode getMode() {
        return mode;
    }

    public UUID getIssuerId() {
        return issuerId;
    }

    public int getDelayMs() {
        return delayMs;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public UUID getActivatedBy() {
        return activatedBy;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
