package com.cartati.switching.routing.client;

import com.cartati.common.logging.TransactionIdMdcFilter;
import com.cartati.switching.routing.dto.FraudEvaluationRequest;
import com.cartati.switching.routing.dto.FraudEvaluationResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Objects;

/** Synchronous client for fraud-service's detection module. */
@Component
public class FraudClient {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public FraudClient(
            @Value("${cartati.downstream.fraud.base-url:http://localhost:8089}") String baseUrl,
            @Value("${cartati.downstream.fraud.timeout-ms:300}") int timeoutMs,
            ObjectMapper objectMapper) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory(timeoutMs))
                .build();
        this.objectMapper = objectMapper;
    }

    public FraudEvaluationResponse evaluate(FraudEvaluationRequest request) {
        byte[] body = restClient.post()
                .uri("/api/fraud/evaluate")
                .header(TransactionIdMdcFilter.HEADER, request.transactionId().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(byte[].class);
        try {
            FraudEvaluationResponse response = objectMapper.readValue(body, FraudEvaluationResponse.class);
            return Objects.requireNonNull(response, "fraud-service returned an empty response");
        } catch (Exception e) {
            throw new RestClientException("fraud-service returned unreadable response", e);
        }
    }

    private static org.springframework.http.client.ClientHttpRequestFactory requestFactory(int timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("fraud timeout must be positive");
        }
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.min(timeoutMs, 2000)));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        return factory;
    }
}
