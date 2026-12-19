package com.cartati.switching.routing.client;

import com.cartati.common.logging.TransactionIdMdcFilter;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.exception.IssuerAuthorizationTimeoutException;
import com.cartati.switching.routing.service.IssuerRoute;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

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

        try {
            return issuerCircuitBreaker.run(
                    () -> executeAuthorization(route, request),
                    failure -> {
                        if (isTimeout(failure)) {
                            throw new IssuerAuthorizationTimeoutException(
                                    "issuer-service authorization exceeded the switch timeout", failure);
                        }
                        throw new RestClientException(
                                "issuer-service unavailable through circuit breaker", failure);
                    });
        } catch (IssuerAuthorizationTimeoutException exception) {
            throw exception;
        } catch (RestClientException exception) {
            if (isTimeout(exception)) {
                throw new IssuerAuthorizationTimeoutException(
                        "issuer-service authorization exceeded the switch timeout", exception);
            }
            throw exception;
        }
    }

    /** Executes one reversal request. Retry policy belongs to ReversalService, never here. */
    public AuthorizationResponse reverse(IssuerRoute route, UUID transactionId) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(transactionId, "transactionId");

        RestClient restClient = RestClient.builder()
                .baseUrl(route.baseUrl())
                .requestFactory(requestFactory(route.timeoutMs()))
                .build();

        AuthorizationResponse response = restClient.post()
                .uri("/api/issuer/authorizations/{transactionId}/reversal", transactionId)
                .header(TransactionIdMdcFilter.HEADER, transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(AuthorizationResponse.class);
        return Objects.requireNonNull(response, "issuer-service returned an empty reversal response");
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

    private static boolean isTimeout(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof TimeoutException || current instanceof SocketTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
