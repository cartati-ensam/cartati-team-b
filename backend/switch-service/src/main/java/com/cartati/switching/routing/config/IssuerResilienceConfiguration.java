package com.cartati.switching.routing.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;

/** Explicit Resilience4j configuration for the synchronous issuer RestClient call. */
@Configuration
@EnableConfigurationProperties({IssuerResilienceProperties.class, IssuerReversalProperties.class})
public class IssuerResilienceConfiguration {

    @Bean
    Customizer<Resilience4JCircuitBreakerFactory> issuerCircuitBreakerCustomizer(
            IssuerResilienceProperties properties) {
        TimeLimiterConfig timeLimiter = TimeLimiterConfig.custom()
                .timeoutDuration(properties.timeoutDuration())
                .cancelRunningFuture(true)
                .build();
        CircuitBreakerConfig circuitBreaker = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(properties.slidingWindowSize())
                .minimumNumberOfCalls(properties.minimumNumberOfCalls())
                .failureRateThreshold(properties.failureRateThreshold())
                .waitDurationInOpenState(properties.waitDurationInOpenState())
                .permittedNumberOfCallsInHalfOpenState(properties.permittedCallsInHalfOpenState())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        return factory -> factory.configure(builder -> builder
                        .timeLimiterConfig(timeLimiter)
                        .circuitBreakerConfig(circuitBreaker),
                "issuer");
    }
}

@ConfigurationProperties(prefix = "cartati.issuer-resilience")
record IssuerResilienceProperties(
        Duration timeoutDuration,
        int slidingWindowSize,
        int minimumNumberOfCalls,
        float failureRateThreshold,
        Duration waitDurationInOpenState,
        int permittedCallsInHalfOpenState) {
}
