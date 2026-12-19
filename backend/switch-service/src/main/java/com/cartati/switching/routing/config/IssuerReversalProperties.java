package com.cartati.switching.routing.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cartati.issuer-reversal")
public record IssuerReversalProperties(int maxAttempts, Duration retryDelay) {

    public IssuerReversalProperties {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("issuer reversal max-attempts must be positive");
        }
        if (retryDelay.isNegative()) {
            throw new IllegalArgumentException("issuer reversal retry-delay must not be negative");
        }
    }
}
