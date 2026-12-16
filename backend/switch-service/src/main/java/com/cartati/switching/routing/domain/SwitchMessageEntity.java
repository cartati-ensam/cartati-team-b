package com.cartati.switching.routing.domain;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "switch_messages")
public class SwitchMessageEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 8)
    private MessageDirection direction;

    @Column(name = "message_type", nullable = false, length = 64)
    private String messageType;

    @Column(name = "peer", nullable = false, length = 64)
    private String peer;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_masked", nullable = false, columnDefinition = "jsonb")
    private JsonNode payloadMasked;

    @Column(name = "latency_ms")
    private Integer latencyMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected SwitchMessageEntity() {
        // Required by JPA.
    }

    public SwitchMessageEntity(UUID id, UUID transactionId, MessageDirection direction,
                                String messageType, String peer, JsonNode payloadMasked,
                                Integer latencyMs, Instant createdAt) {
        this.id = id;
        this.transactionId = transactionId;
        this.direction = direction;
        this.messageType = messageType;
        this.peer = peer;
        this.payloadMasked = payloadMasked;
        this.latencyMs = latencyMs;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public MessageDirection getDirection() {
        return direction;
    }

    public String getMessageType() {
        return messageType;
    }

    public String getPeer() {
        return peer;
    }

    public JsonNode getPayloadMasked() {
        return payloadMasked;
    }

    public Integer getLatencyMs() {
        return latencyMs;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
