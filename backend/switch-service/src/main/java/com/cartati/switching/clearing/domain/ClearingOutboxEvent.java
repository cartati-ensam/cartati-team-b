package com.cartati.switching.clearing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Nom d'entité explicite : évite un conflit si le module routing a aussi une entité OutboxEvent. */
@Entity(name = "ClearingOutboxEvent")
@Table(name = "outbox_events")
public class ClearingOutboxEvent {

    public static final String FILE_READY = "clearing.file.ready";

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private String aggregateId;

    @Column(name = "event_type", nullable = false, updatable = false)
    private String eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false, updatable = false)
    private Map<String, Object> payload;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected ClearingOutboxEvent() {}

    public ClearingOutboxEvent(String aggregateId, String eventType, Map<String, Object> payload) {
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
    }

    public void markPublished(Instant at) { this.publishedAt = at; }

    public Long getId() { return id; }
    public String getEventType() { return eventType; }
    public Map<String, Object> getPayload() { return payload; }
}
