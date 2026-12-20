package com.cartati.switching.routing.service;

import com.cartati.switching.routing.client.IssuerClient;
import com.cartati.switching.routing.config.IssuerReversalProperties;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.ReversalEntity;
import com.cartati.switching.routing.domain.ReversalStatus;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.repository.ReversalRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.UUID;

/** Sends the idempotent issuer reversal and retries only that operation. */
@Service
public class ReversalService {

    private static final String TIMEOUT_REASON = "AUTHORIZATION_TIMEOUT";
    private static final String ACQUIRER_REASON = "ACQUIRER_REQUEST";

    private final IssuerClient issuerClient;
    private final ReversalRepository reversalRepository;
    private final TransactionJournalService journal;
    private final ObjectMapper objectMapper;
    private final IssuerReversalProperties properties;

    public ReversalService(IssuerClient issuerClient,
                           ReversalRepository reversalRepository,
                           TransactionJournalService journal,
                           ObjectMapper objectMapper,
                           IssuerReversalProperties properties) {
        this.issuerClient = issuerClient;
        this.reversalRepository = reversalRepository;
        this.journal = journal;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void reverseAfterAuthorizationTimeout(IssuerRoute route, UUID transactionId) {
        ReversalEntity reversal = reversalRepository.findByTransactionId(transactionId)
                .orElseGet(() -> reversalRepository.save(new ReversalEntity(
                        UUID.randomUUID(), transactionId, TIMEOUT_REASON, Instant.now())));

        if (reversal.getStatus() == ReversalStatus.CONFIRMED) {
            return;
        }

        RestClientException lastFailure = null;
        for (int attempt = 1; attempt <= properties.maxAttempts(); attempt++) {
            reversal.setAttempts(attempt);
            reversal.setStatus(ReversalStatus.SENT);
            reversalRepository.save(reversal);

            long started = System.nanoTime();
            journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                    "reversal.request", "issuer", reversalPayload(transactionId, attempt), null);
            try {
                AuthorizationResponse response = issuerClient.reverse(route, transactionId);
                journal.recordMessage(transactionId, MessageDirection.INBOUND,
                        "reversal.response", "issuer", objectMapper.valueToTree(response),
                        elapsedMs(started));
                reversal.setStatus(ReversalStatus.CONFIRMED);
                reversalRepository.save(reversal);
                return;
            } catch (RestClientException exception) {
                lastFailure = exception;
                journal.recordMessage(transactionId, MessageDirection.INBOUND,
                        "reversal.failure", "issuer", failurePayload(transactionId, attempt),
                        elapsedMs(started));
                if (attempt < properties.maxAttempts()) {
                    pauseBeforeRetry(reversal, transactionId);
                }
            }
        }

        reversal.setStatus(ReversalStatus.FAILED);
        reversalRepository.save(reversal);
        throw lastFailure == null
                ? new RestClientException("issuer reversal failed without a downstream error")
                : lastFailure;
    }

    /** Sends the public acquirer reversal once; the acquirer owns transport retries. */
    public AuthorizationResponse reverseFromAcquirer(IssuerRoute route, UUID transactionId) {
        ReversalEntity reversal = reversalRepository.findByTransactionId(transactionId)
                .orElseGet(() -> reversalRepository.save(new ReversalEntity(
                        UUID.randomUUID(), transactionId, ACQUIRER_REASON, Instant.now())));

        if (reversal.getStatus() == ReversalStatus.CONFIRMED) {
            return new AuthorizationResponse(transactionId, com.cartati.common.status.TransactionStatus.ANNULEE,
                    null, null, null, Instant.now());
        }

        int attempt = reversal.getAttempts() + 1;
        reversal.setAttempts(attempt);
        reversal.setStatus(ReversalStatus.SENT);
        reversalRepository.save(reversal);
        long started = System.nanoTime();
        journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                "reversal.request", "issuer", reversalPayload(transactionId, attempt, ACQUIRER_REASON), null);
        try {
            AuthorizationResponse response = issuerClient.reverse(route, transactionId);
            journal.recordMessage(transactionId, MessageDirection.INBOUND,
                    "reversal.response", "issuer", objectMapper.valueToTree(response),
                    elapsedMs(started));
            reversal.setStatus(ReversalStatus.CONFIRMED);
            reversalRepository.save(reversal);
            return response;
        } catch (RestClientException exception) {
            journal.recordMessage(transactionId, MessageDirection.INBOUND,
                    "reversal.failure", "issuer", failurePayload(transactionId, attempt, ACQUIRER_REASON),
                    elapsedMs(started));
            reversal.setStatus(ReversalStatus.FAILED);
            reversalRepository.save(reversal);
            throw exception;
        }
    }

    private void pauseBeforeRetry(ReversalEntity reversal, UUID transactionId) {
        try {
            Thread.sleep(properties.retryDelay().toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            reversal.setStatus(ReversalStatus.FAILED);
            reversalRepository.save(reversal);
            throw new RestClientException(
                    "issuer reversal retry interrupted for transactionId " + transactionId, exception);
        }
    }

    private ObjectNode reversalPayload(UUID transactionId, int attempt) {
        return reversalPayload(transactionId, attempt, TIMEOUT_REASON);
    }

    private ObjectNode reversalPayload(UUID transactionId, int attempt, String reason) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("transactionId", transactionId.toString());
        payload.put("reason", reason);
        payload.put("attempt", attempt);
        return payload;
    }

    private ObjectNode failurePayload(UUID transactionId, int attempt) {
        return failurePayload(transactionId, attempt, TIMEOUT_REASON);
    }

    private ObjectNode failurePayload(UUID transactionId, int attempt, String reason) {
        ObjectNode payload = reversalPayload(transactionId, attempt, reason);
        payload.put("status", "DOWNSTREAM_ERROR");
        return payload;
    }

    private static int elapsedMs(long started) {
        return (int) Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }
}
