package com.cartati.switching.routing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "bin_routes")
public class BinRouteEntity {

    @Id
    @Column(name = "bin_prefix", nullable = false, length = 6)
    private String binPrefix;

    @Column(name = "issuer_id", nullable = false)
    private UUID issuerId;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BinRouteEntity() {
        // Required by JPA.
    }

    public BinRouteEntity(String binPrefix, UUID issuerId, boolean active, Instant createdAt) {
        this.binPrefix = binPrefix;
        this.issuerId = issuerId;
        this.active = active;
        this.createdAt = createdAt;
    }

    public String getBinPrefix() {
        return binPrefix;
    }

    public UUID getIssuerId() {
        return issuerId;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
