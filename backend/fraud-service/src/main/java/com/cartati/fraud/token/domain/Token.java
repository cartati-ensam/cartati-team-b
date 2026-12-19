package com.cartati.fraud.token.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "tokens")
public class Token {

    @Id
    @Column(name = "token", length = 64)
    private String token;

    @Column(name = "pan_encrypted", nullable = false, updatable = false)
    private byte[] panEncrypted;

    @Column(name = "issuer_id", nullable = false, updatable = false)
    private String issuerId;

    @Column(name = "device_id", nullable = false, updatable = false)
    private String deviceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TokenStatus status;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    protected Token() {}

    public Token(String token, byte[] panEncrypted, String issuerId, String deviceId, Instant expiresAt) {
        this.token = token;
        this.panEncrypted = panEncrypted;
        this.issuerId = issuerId;
        this.deviceId = deviceId;
        this.expiresAt = expiresAt;
        this.status = TokenStatus.ACTIVE;
    }

    public void revoke() { if (status == TokenStatus.ACTIVE) status = TokenStatus.REVOKED; }

    public String getToken() { return token; }
    public byte[] getPanEncrypted() { return panEncrypted; }
    public String getIssuerId() { return issuerId; }
    public String getDeviceId() { return deviceId; }
    public TokenStatus getStatus() { return status; }
    public Instant getExpiresAt() { return expiresAt; }
}
