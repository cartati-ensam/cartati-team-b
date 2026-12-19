package com.cartati.switching.routing.client;

import com.cartati.common.logging.TransactionIdMdcFilter;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.service.IssuerRoute;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Objects;

/** Synchronous client for the issuer-service authorization contract. */
@Component
public class IssuerClient {

    private static final String ISSUER_CIRCUIT = "issuer";

    private final CircuitBreaker issuerCircuitBreaker;

    public IssuerClient(CircuitBreakerFactory<?, ?> circuitBreakerFactory) {
        this.issuerCircuitBreaker = circuitBreakerFactory.create(ISSUER_CIRCUIT);
    }

    public AuthorizationResponse authorize(IssuerRoute route, AuthorizationRequest request) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(request, "request");

        return issuerCircuitBreaker.run(
                () -> executeAuthorization(route, request),
                failure -> {
                    throw new RestClientException("issuer-service unavailable through circuit breaker", failure);
                });
    }

    private AuthorizationResponse executeAuthorization(IssuerRoute route, AuthorizationRequest request) {
        RestClient restClient = RestClient.builder()
                .baseUrl(route.baseUrl())
                .requestFactory(requestFactory(route.timeoutMs()))
                .build();

        AuthorizationResponse response = restClient.post()
                .uri("/api/issuer/authorizations")
                .header(TransactionIdMdcFilter.HEADER, request.transactionId().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(AuthorizationResponse.class);
        return Objects.requireNonNull(response, "issuer-service returned an empty response");
    }

    private static org.springframework.http.client.ClientHttpRequestFactory requestFactory(int timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("issuer timeout must be positive");
        }
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.min(timeoutMs, 2000)));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        return factory;
    }
}
