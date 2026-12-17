package com.cartati.switching.routing.client;

import com.cartati.common.logging.TransactionIdMdcFilter;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.service.IssuerRoute;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Objects;

/** Synchronous client for the issuer-service authorization contract. */
@Component
public class IssuerClient {

    public AuthorizationResponse authorize(IssuerRoute route, AuthorizationRequest request) {
        Objects.requireNonNull(route, "route");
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
