package com.cartati.switching.clearing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "cartati.clearing")
public record ClearingProperties(
    @DefaultValue("MAD") String currency,
    @DefaultValue("") String accessToken,
    @DefaultValue Events events,
    @DefaultValue Outbox outbox) {

    public record Events(@DefaultValue("cartati.events") String exchange) {}

    public record Outbox(@DefaultValue("true") boolean enabled, @DefaultValue("2000") long pollMs) {}
}
