package com.cartati.switching.routing.service;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.client.IssuerClient;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.RefundStatus;
import com.cartati.switching.routing.domain.SwitchRefundEntity;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.dto.RefundRequest;
import com.cartati.switching.routing.dto.RefundResponse;
import com.cartati.switching.routing.dto.IssuerRefundResponse;
import com.cartati.switching.routing.exception.IssuerRefundRejectedException;
import com.cartati.switching.routing.exception.InvalidRefundStatusException;
import com.cartati.switching.routing.exception.RefundExceedsPaymentException;
import com.cartati.switching.routing.exception.UnknownTransactionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;

/** Routes total or partial refunds to the issuer and records successful money movements. */
@Service
public class RefundService {

    private final BinRoutingService binRoutingService;
    private final IssuerClient issuerClient;
    private final TransactionJournalService journal;
    private final com.cartati.switching.routing.repository.SwitchRefundRepository refundRepository;
    private final ObjectMapper objectMapper;

    public RefundService(BinRoutingService binRoutingService,
                         IssuerClient issuerClient,
                         TransactionJournalService journal,
                         com.cartati.switching.routing.repository.SwitchRefundRepository refundRepository,
                         ObjectMapper objectMapper) {
        this.binRoutingService = binRoutingService;
        this.issuerClient = issuerClient;
        this.journal = journal;
        this.refundRepository = refundRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * The payment row is locked for the whole local decision. This serializes partial refunds,
     * while the refundId primary key and fingerprint make retries safe.
     */
    @Transactional
    public RefundResponse refund(RefundRequest request) {
        Objects.requireNonNull(request, "request");
        try (var ignored = TransactionMdc.open(request.transactionId())) {
            String fingerprint = requestFingerprint(request);
            var existing = refundRepository.findById(request.refundId());
            if (existing.isPresent()) {
                return replayOrConflict(existing.get(), request, fingerprint);
            }

            SwitchTransactionEntity transaction = journal.findTransactionForUpdate(request.transactionId())
                    .orElseThrow(() -> new UnknownTransactionException(request.transactionId()));
            journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                    "refund.request", "acquirer", requestPayload(request), null);

            if (transaction.getStatus() != TransactionStatus.CAPTUREE) {
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "refund.error", "acquirer", errorPayload("INVALID_STATUS_TRANSITION"), null);
                throw new InvalidRefundStatusException(request.transactionId(), transaction.getStatus());
            }

            long alreadyRefunded = refundRepository.sumCompletedAmount(request.transactionId());
            if (request.amountMinor() > transaction.getAmountMinor() - alreadyRefunded) {
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "refund.error", "acquirer", errorPayload("REFUND_EXCEEDS_PAYMENT"), null);
                throw new RefundExceedsPaymentException(request.transactionId());
            }

            // The BIN selected the issuer during authorization. The issuer identity is now
            // frozen on the transaction so a later BIN-route change cannot redirect the refund.
            IssuerRoute route = binRoutingService.findActiveRouteByIssuerId(transaction.getIssuerId())
                    .orElse(null);
            if (route == null) {
                return refuseBankUnavailable(request, "No active issuer route for the recorded issuer");
            }

            SwitchRefundEntity pending = new SwitchRefundEntity(
                    request.refundId(), request.transactionId(), transaction.getIssuerId(),
                    request.amountMinor(), RefundStatus.PENDING, fingerprint,
                    Instant.now().truncatedTo(ChronoUnit.MICROS));
            refundRepository.saveAndFlush(pending);
            pending.setStatus(RefundStatus.SENT);
            refundRepository.saveAndFlush(pending);

            long issuerStarted = System.nanoTime();
            journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                    "refund.request", "issuer", requestPayload(request), null);
            try {
                IssuerRefundResponse issuerResponse = issuerClient.refund(route, request);
                // The current switch_refunds schema has one stable journal timestamp. Reuse it
                // as respondedAt so an idempotent retry returns byte-for-byte the same response.
                RefundResponse response = normalizeResponse(issuerResponse, request, pending.getCreatedAt());
                journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                        "refund.response", "issuer", responsePayload(response, request.amountMinor()),
                        elapsedMs(issuerStarted));

                if (response.status() == TransactionStatus.REMBOURSEE) {
                    pending.setStatus(RefundStatus.REMBOURSEE);
                    refundRepository.saveAndFlush(pending);
                } else {
                    // BANQUE_INDISPONIBLE is transient: do not keep a failed refund row.
                    refundRepository.delete(pending);
                }
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "refund.response", "acquirer", responsePayload(response, request.amountMinor()), null);
                return response;
            } catch (IssuerRefundRejectedException exception) {
                refundRepository.delete(pending);
                journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                        "refund.error", "issuer", errorPayload(exception.getCode()), elapsedMs(issuerStarted));
                throw exception;
            } catch (RestClientException exception) {
                refundRepository.delete(pending);
                return refuseBankUnavailable(request, "issuer-service did not answer within the refund budget");
            }
        }
    }

    private RefundResponse replayOrConflict(SwitchRefundEntity existing, RefundRequest request,
                                            String fingerprint) {
        if (existing.getRequestFingerprint() != null
                && !existing.getRequestFingerprint().equals(fingerprint)) {
            throw new com.cartati.switching.routing.exception.IdempotencyConflictException(
                    existing.getTransactionId());
        }
        if (!existing.getTransactionId().equals(request.transactionId())
                || existing.getAmountMinor() != request.amountMinor()) {
            throw new com.cartati.switching.routing.exception.IdempotencyConflictException(
                    existing.getTransactionId());
        }
        if (existing.getStatus() != RefundStatus.REMBOURSEE) {
            // A transient response is never persisted; this only protects against a manually
            // interrupted PENDING/SENT row and lets the caller retry the same refundId.
            throw new IllegalStateException("refundId is already being processed: " + request.refundId());
        }
        return new RefundResponse(existing.getRefundId(), existing.getTransactionId(),
                TransactionStatus.REMBOURSEE, null, existing.getCreatedAt());
    }

    private RefundResponse refuseBankUnavailable(RefundRequest request, String reason) {
        journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                "refund.error", "issuer", errorPayload(RefusalCode.BANQUE_INDISPONIBLE.name()), null);
        RefundResponse response = new RefundResponse(request.refundId(), request.transactionId(),
                TransactionStatus.REFUSEE, RefusalCode.BANQUE_INDISPONIBLE,
                Instant.now());
        journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                "refund.response", "acquirer", responsePayload(response, request.amountMinor()), null);
        return response;
    }

    private RefundResponse normalizeResponse(IssuerRefundResponse response, RefundRequest request,
                                             Instant stableRespondedAt) {
        if (response == null || response.status() == null) {
            throw new RestClientException("issuer-service returned an invalid refund response");
        }
        return new RefundResponse(
                request.refundId(), request.transactionId(), response.status(),
                response.refusalCode(),
                stableRespondedAt);
    }

    private String requestFingerprint(RefundRequest request) {
        String canonical = request.transactionId() + "\u001F" + request.amountMinor()
                + "\u001F" + request.currency();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private ObjectNode requestPayload(RefundRequest request) {
        return objectMapper.createObjectNode()
                .put("refundId", request.refundId().toString())
                .put("transactionId", request.transactionId().toString())
                .put("amountMinor", request.amountMinor())
                .put("currency", request.currency());
    }

    private ObjectNode responsePayload(RefundResponse response, long amountMinor) {
        ObjectNode payload = objectMapper.createObjectNode()
                .put("refundId", response.refundId().toString())
                .put("transactionId", response.transactionId().toString())
                .put("status", response.status().name())
                .put("amountMinor", amountMinor);
        if (response.refusalCode() != null) {
            payload.put("refusalCode", response.refusalCode().name());
        }
        return payload;
    }

    private ObjectNode errorPayload(String code) {
        return objectMapper.createObjectNode().put("code", code);
    }

    private static int elapsedMs(long started) {
        return (int) Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }
}
