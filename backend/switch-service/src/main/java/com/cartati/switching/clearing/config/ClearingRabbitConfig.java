package com.cartati.switching.clearing.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClearingRabbitConfig {

    private static final Logger log = LoggerFactory.getLogger(ClearingRabbitConfig.class);

    /** Déclaré de façon idempotente au démarrage. Exchange "clearing" (README de contracts/events). */
    @Bean
    TopicExchange clearingEventsExchange(ClearingProperties props) {
        return ExchangeBuilder.topicExchange(props.events().exchange()).durable(true).build();
    }

    /** Message sans file liée : le broker le renvoie. On le signale au lieu de le perdre en silence. */
    @Bean
    RabbitTemplateCustomizer clearingReturnsLogging() {
        return template -> template.setReturnsCallback(r -> log.error(
            "event not routed to any queue exchange={} routingKey={} (is the consumer queue declared and bound?)",
            r.getExchange(), r.getRoutingKey()));
    }
}
