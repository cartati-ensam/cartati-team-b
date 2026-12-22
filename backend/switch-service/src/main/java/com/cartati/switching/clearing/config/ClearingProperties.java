package com.cartati.switching.clearing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "cartati.clearing")
public record ClearingProperties(
    @DefaultValue("MAD") String currency,
    @DefaultValue("") String accessToken,
    @DefaultValue Events events,
    @DefaultValue Outbox outbox) {

    /**
     * "clearing" is the exchange named in contracts/events/clearing.file.ready.schema.json and the one
     * issuer-service binds its queue to. Any other name and the event is never routed to reconciliation.
     */
    public record Events(@DefaultValue("clearing") String exchange) {}

    public record Outbox(@DefaultValue("true") boolean enabled, @DefaultValue("2000") long pollMs) {}
}
