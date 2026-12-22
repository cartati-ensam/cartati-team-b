package com.cartati.switching.routing.domain;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "switch_transactions")
public class SwitchTransactionEntity {

    @Id
    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "acquirer_id", nullable = false, length = 64)
    private String acquirerId;

    @Column(name = "issuer_id")
    private UUID issuerId;

    @Column(name = "amount_cents", nullable = false)
    private long amountMinor;

    // V7 creates CHAR(3): without this, ddl-auto=validate refuses to start (it expects varchar).
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = "MAD";

    @Column(name = "card_bin", nullable = false, length = 6)
    private String cardBin;

    @Column(name = "pan_masked", nullable = false, length = 19)
    private String panMasked;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private TransactionStatus status = TransactionStatus.EN_ATTENTE;

    @Enumerated(EnumType.STRING)
    @Column(name = "refusal_code", length = 32)
    private RefusalCode refusalCode;

    @Column(name = "fraud_decision", length = 8)
    private String fraudDecision;

    @Column(name = "request_fingerprint", length = 64)
    private String requestFingerprint;

    @Column(name = "authorization_code", length = 32)
    private String authorizationCode;

    @Column(name = "request_at", nullable = false)
    private Instant requestAt;

    @Column(name = "response_at")
    private Instant responseAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SwitchTransactionEntity() {
        // Required by JPA.
    }

    public SwitchTransactionEntity(UUID transactionId, String idempotencyKey, String acquirerId,
                                   UUID issuerId, long amountMinor, String cardBin, String panMasked,
                                   Instant requestAt, Instant createdAt) {
        this.transactionId = transactionId;
        this.idempotencyKey = idempotencyKey;
        this.acquirerId = acquirerId;
        this.issuerId = issuerId;
        this.amountMinor = amountMinor;
        this.cardBin = cardBin;
        this.panMasked = panMasked;
        this.requestAt = requestAt;
        this.createdAt = createdAt;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getAcquirerId() {
        return acquirerId;
    }

    public UUID getIssuerId() {
        return issuerId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getCardBin() {
        return cardBin;
    }

    public String getPanMasked() {
        return panMasked;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public void setStatus(TransactionStatus status) {
        this.status = status;
    }

    public RefusalCode getRefusalCode() {
        return refusalCode;
    }

    public void setRefusalCode(RefusalCode refusalCode) {
        this.refusalCode = refusalCode;
    }

    public String getFraudDecision() {
        return fraudDecision;
    }

    public void setFraudDecision(String fraudDecision) {
        this.fraudDecision = fraudDecision;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public void setRequestFingerprint(String requestFingerprint) {
        this.requestFingerprint = requestFingerprint;
    }

    public String getAuthorizationCode() {
        return authorizationCode;
    }

    public void setAuthorizationCode(String authorizationCode) {
        this.authorizationCode = authorizationCode;
    }

    public Instant getRequestAt() {
        return requestAt;
    }

    public Instant getResponseAt() {
        return responseAt;
    }

    public void setResponseAt(Instant responseAt) {
        this.responseAt = responseAt;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
