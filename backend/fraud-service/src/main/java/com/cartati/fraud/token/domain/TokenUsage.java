package com.cartati.fraud.token.domain;

import jakarta.persistence.*;
import java.util.UUID;

/** Journal : une ligne par résolution, réussie ou refusée. Jamais de PAN. */
@Entity
@Table(name = "token_usage_log")
public class TokenUsage {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private String token;

    @Column(name = "transaction_id", updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TokenUsageResult result;

    protected TokenUsage() {}

    public TokenUsage(String token, UUID transactionId, TokenUsageResult result) {
        this.token = token;
        this.transactionId = transactionId;
        this.result = result;
    }

    public String getToken() { return token; }
}
