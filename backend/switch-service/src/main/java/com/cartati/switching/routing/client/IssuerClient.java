package com.cartati.switching.routing.client;

import com.cartati.common.logging.TransactionIdMdcFilter;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.dto.FaultType;
import com.cartati.switching.routing.dto.IssuerRefundResponse;
import com.cartati.switching.routing.dto.RefundRequest;
import com.cartati.switching.routing.exception.IssuerRefundRejectedException;
import com.cartati.switching.routing.exception.IssuerAuthorizationTimeoutException;
import com.cartati.switching.routing.exception.IssuerRefundTimeoutException;
import com.cartati.switching.routing.service.IssuerRoute;
import com.cartati.switching.routing.service.FaultModeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.cloud.client.circuitbreaker.CircuitBreaker;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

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
    private final FaultModeService faultModeService;
    private final ObjectMapper objectMapper;

    public IssuerClient(CircuitBreakerFactory<?, ?> circuitBreakerFactory,
                        FaultModeService faultModeService,
                        ObjectMapper objectMapper) {
        this.issuerCircuitBreaker = circuitBreakerFactory.create(ISSUER_CIRCUIT);
        this.faultModeService = faultModeService;
        this.objectMapper = objectMapper;
    }

    public AuthorizationResponse authorize(IssuerRoute route, AuthorizationRequest request) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(request, "request");
        FaultModeService.FaultSnapshot faultSnapshot = faultModeService.snapshot();
        faultModeService.recordAppliedFaults(faultSnapshot, request.transactionId());

        try {
            return issuerCircuitBreaker.run(
                    () -> executeAuthorizationWithFaults(route, request, faultSnapshot),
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

    /**
     * Faults deliberately run inside the existing circuit breaker and its three-second
     * time limiter. A slow bank must therefore follow the normal timeout and reversal path.
     */
    private AuthorizationResponse executeAuthorizationWithFaults(
            IssuerRoute route, AuthorizationRequest request,
            FaultModeService.FaultSnapshot faultSnapshot) {
        if (faultSnapshot.enabled(FaultType.BANQUE_INDISPONIBLE)) {
            throw new RestClientException("fault=BANQUE_INDISPONIBLE: issuer call skipped");
        }

        if (faultSnapshot.enabled(FaultType.BANQUE_LENTE)) {
            try {
                Thread.sleep(faultSnapshot.delayMs(FaultType.BANQUE_LENTE));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IssuerAuthorizationTimeoutException(
                        "fault=BANQUE_LENTE interrupted by the issuer timeout", exception);
            }
        }

        AuthorizationResponse response = executeAuthorization(route, request);

        if (faultSnapshot.enabled(FaultType.MESSAGE_DUPLIQUE)) {
            // The same request and transactionId are deliberately sent twice. CFL-89 on the
            // issuer side owns debit idempotency; the switch returns the first response.
            try {
                executeAuthorization(route, request);
            } catch (RuntimeException duplicateException) {
                // Duplicate send is a fault-injection action; do not turn the original
                // issuer decision into a refusal.
                org.slf4j.LoggerFactory.getLogger(IssuerClient.class)
                        .warn("fault=MESSAGE_DUPLIQUE duplicate issuer call failed for tx={}: {}",
                                request.transactionId(), duplicateException.getMessage());
            }
        }

        if (faultSnapshot.enabled(FaultType.REPONSE_PERDUE)) {
            // The issuer may already have debited. The timeout fallback in authorize() then
            // invokes the existing automatic reversal flow with this transactionId.
            throw new RestClientException(
                    "fault=REPONSE_PERDUE: issuer response discarded",
                    new SocketTimeoutException("simulated lost issuer response"));
        }
        return response;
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

    /** Routes a refund to the issuer without changing refundId or transactionId. */
    public IssuerRefundResponse refund(IssuerRoute route, RefundRequest request) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(request, "request");

        try {
            return issuerCircuitBreaker.run(
                    () -> executeRefund(route, request),
                    failure -> {
                        if (failure instanceof IssuerRefundRejectedException rejected) {
                            throw rejected;
                        }
                        if (isTimeout(failure)) {
                            throw new IssuerRefundTimeoutException(
                                    "issuer-service refund exceeded the switch timeout", failure);
                        }
                        throw new RestClientException(
                                "issuer-service refund unavailable through circuit breaker", failure);
                    });
        } catch (IssuerRefundTimeoutException exception) {
            throw exception;
        } catch (IssuerRefundRejectedException exception) {
            throw exception;
        } catch (RestClientException exception) {
            if (isTimeout(exception)) {
                throw new IssuerRefundTimeoutException(
                        "issuer-service refund exceeded the switch timeout", exception);
            }
            throw exception;
        }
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

    private IssuerRefundResponse executeRefund(IssuerRoute route, RefundRequest request) {
        RestClient restClient = RestClient.builder()
                .baseUrl(route.baseUrl())
                .requestFactory(requestFactory(route.timeoutMs()))
                .build();

        try {
            IssuerRefundResponse response = restClient.post()
                    .uri("/api/issuer/refunds")
                    .header(TransactionIdMdcFilter.HEADER, request.transactionId().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(IssuerRefundResponse.class);
            return Objects.requireNonNull(response, "issuer-service returned an empty refund response");
        } catch (RestClientResponseException exception) {
            String code = problemCode(exception);
            if (code != null) {
                throw new IssuerRefundRejectedException(
                        exception.getStatusCode().value(), code, request.transactionId(), exception);
            }
            throw exception;
        }
    }

    private String problemCode(RestClientResponseException exception) {
        try {
            JsonNode body = objectMapper.readTree(exception.getResponseBodyAsString());
            String code = body.path("code").asText(null);
            return code == null || code.isBlank() ? null : code;
        } catch (Exception ignored) {
            return null;
        }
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
