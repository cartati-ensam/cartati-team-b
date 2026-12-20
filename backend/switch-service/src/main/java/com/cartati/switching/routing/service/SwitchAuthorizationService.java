package com.cartati.switching.routing.service;

import com.cartati.common.card.PanMasking;
import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.client.FraudClient;
import com.cartati.switching.routing.client.IssuerClient;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.dto.FraudEvaluationRequest;
import com.cartati.switching.routing.dto.FraudEvaluationResponse;
import com.cartati.switching.routing.exception.IssuerAuthorizationTimeoutException;
import com.cartati.switching.routing.exception.IdempotencyConflictException;
import com.cartati.switching.routing.exception.InvalidStatusTransitionException;
import com.cartati.switching.routing.exception.UnknownBinException;
import com.cartati.switching.routing.exception.UnknownTransactionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Orchestrates the first synchronous authorization path of the routing module. */
@Service
public class SwitchAuthorizationService {

    private static final Logger LOG = LoggerFactory.getLogger(SwitchAuthorizationService.class);
    private static final String DEFAULT_ACQUIRER = "acquirer-service";
    private static final Duration IDEMPOTENCY_WAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration IDEMPOTENCY_POLL_INTERVAL = Duration.ofMillis(25);

    private final BinRoutingService binRoutingService;
    private final FraudClient fraudClient;
    private final IssuerClient issuerClient;
    private final ReversalService reversalService;
    private final TransactionJournalService journal;
    private final ObjectMapper objectMapper;
    private final SecretKeySpec panHashKey;

    public SwitchAuthorizationService(BinRoutingService binRoutingService,
                                       FraudClient fraudClient,
                                       IssuerClient issuerClient,
                                       ReversalService reversalService,
                                       TransactionJournalService journal,
                                       ObjectMapper objectMapper,
                                       @Value("${cartati.pan-hash-key}") String panHashKey) {
        this.binRoutingService = binRoutingService;
        this.fraudClient = fraudClient;
        this.issuerClient = issuerClient;
        this.reversalService = reversalService;
        this.journal = journal;
        this.objectMapper = objectMapper;
        this.panHashKey = decodePanHashKey(panHashKey);
    }

    public AuthorizationResponse authorize(AuthorizationRequest request, String acquirerId) {
        Objects.requireNonNull(request, "request");
        String effectiveAcquirer = acquirerId == null || acquirerId.isBlank()
                ? DEFAULT_ACQUIRER : acquirerId;

        try (var ignored = TransactionMdc.open(request.transactionId())) {
            String bin = request.pan().substring(0, 6);
            String maskedPan = PanMasking.mask(request.pan());
            String requestFingerprint = requestFingerprint(request, effectiveAcquirer);

            var knownTransaction = journal.findTransaction(request.transactionId()).orElse(null);
            if (knownTransaction != null) {
                assertSameRequest(knownTransaction, requestFingerprint, request, effectiveAcquirer,
                        bin, maskedPan);
                knownTransaction = awaitIfInProgress(knownTransaction);
                if (!isOtpResubmission(knownTransaction, request)) {
                    journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                            "authorization.request", "acquirer", objectMapper.valueToTree(request), null);
                    return replayAndJournal(knownTransaction, request);
                }
            }

            IssuerRoute route;
            try {
                route = binRoutingService.route(bin);
            } catch (UnknownBinException exception) {
                // There is no issuer before routing. V3 keeps this refusal journalable with
                // a null issuer_id instead of inventing a technical issuer row.
                LOG.info("no issuer route for BIN; refusing and journaling transaction");
                var opened = journal.openOrGetTransaction(
                        request.transactionId(), request.transactionId().toString(), effectiveAcquirer,
                        null, request.amountMinor(), bin, maskedPan, requestFingerprint);
                journal.updateCurrency(request.transactionId(), request.currency());
                assertSameRequest(opened.transaction(), requestFingerprint, request, effectiveAcquirer,
                        bin, maskedPan);
                if (!opened.created()) {
                    SwitchTransactionEntity completed = awaitIfInProgress(opened.transaction());
                    journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                            "authorization.request", "acquirer", objectMapper.valueToTree(request), null);
                    return replayAndJournal(completed, request);
                }
                journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                        "authorization.request", "acquirer", objectMapper.valueToTree(request), null);
                AuthorizationResponse response = refused(request, RefusalCode.CARTE_INCONNUE, maskedPan);
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "authorization.response", "acquirer", objectMapper.valueToTree(response), null);
                journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                        RefusalCode.CARTE_INCONNUE, null, response.respondedAt());
                return response;
            }

            var opened = journal.openOrGetTransaction(
                    request.transactionId(), request.transactionId().toString(), effectiveAcquirer,
                    route.issuerId(), request.amountMinor(), bin, maskedPan, requestFingerprint);
            journal.updateCurrency(request.transactionId(), request.currency());
            var transaction = opened.transaction();
            assertSameRequest(transaction, requestFingerprint, request, effectiveAcquirer, bin, maskedPan);
            if (!opened.created()) {
                transaction = awaitIfInProgress(transaction);
            }
            journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                    "authorization.request", "acquirer", objectMapper.valueToTree(request), null);

            boolean otpResubmission = isOtpResubmission(transaction, request);
            if (!opened.created() && !otpResubmission) {
                return replayAndJournal(transaction, request);
            }
            String fraudDecision = transaction.getFraudDecision();

            if (!otpResubmission) {
                FraudEvaluationRequest fraudRequest = new FraudEvaluationRequest(
                        request.transactionId(), panHash(request.pan()), request.amountMinor(),
                        request.currency(), request.merchantCountry());
                long fraudStarted = System.nanoTime();
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "fraud.evaluate.request", "fraud", safeFraudJournalPayload(fraudRequest), null);

                FraudEvaluationResponse fraudResponse;
                try {
                    fraudResponse = fraudClient.evaluate(fraudRequest);
                } catch (RestClientException exception) {
                    LOG.warn("fraud-service unavailable; refusing transaction");
                    journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                            RefusalCode.BANQUE_INDISPONIBLE, null, Instant.now());
                    return refused(request, RefusalCode.BANQUE_INDISPONIBLE, maskedPan);
                }
                journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                        "fraud.evaluate.response", "fraud", objectMapper.valueToTree(fraudResponse),
                        elapsedMs(fraudStarted));
                fraudDecision = fraudResponse.decision();

                if ("DENY".equalsIgnoreCase(fraudResponse.decision())) {
                    journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                            RefusalCode.SUSPICION_FRAUDE, "DENY", Instant.now());
                    return refused(request, RefusalCode.SUSPICION_FRAUDE, maskedPan);
                }
            } else {
                LOG.info("OTP resubmission; reusing the stored fraud decision");
            }
            long issuerStarted = System.nanoTime();
            journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                    "authorization.request", "issuer", objectMapper.valueToTree(request), null);
            AuthorizationResponse issuerResponse;
            try {
                issuerResponse = issuerClient.authorize(route, request);
            } catch (IssuerAuthorizationTimeoutException exception) {
                LOG.warn("issuer-service authorization timed out; sending reversal");
                try {
                    reversalService.reverseAfterAuthorizationTimeout(route, request.transactionId());
                } catch (RestClientException reversalException) {
                    LOG.error("issuer-service reversal failed after all retries", reversalException);
                }
                journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                        RefusalCode.BANQUE_INDISPONIBLE, fraudDecision, Instant.now());
                return refused(request, RefusalCode.BANQUE_INDISPONIBLE, maskedPan);
            } catch (RestClientException exception) {
                LOG.warn("issuer-service unavailable; refusing transaction");
                journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                        RefusalCode.BANQUE_INDISPONIBLE, fraudDecision, Instant.now());
                return refused(request, RefusalCode.BANQUE_INDISPONIBLE, maskedPan);
            }
            issuerResponse = normalizeResponse(issuerResponse, maskedPan);
            journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                    "authorization.response", "issuer", objectMapper.valueToTree(issuerResponse),
                    elapsedMs(issuerStarted));

            journal.completeTransaction(request.transactionId(), issuerResponse.status(),
                    issuerResponse.refusalCode(), fraudDecision, issuerResponse.authorizationCode(),
                    issuerResponse.respondedAt());
            return issuerResponse;
        }
    }

    /** Returns the current journal state without calling fraud-service or issuer-service. */
    public AuthorizationResponse getAuthorizationStatus(java.util.UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        try (var ignored = TransactionMdc.open(transactionId)) {
            SwitchTransactionEntity transaction = journal.findTransaction(transactionId)
                    .orElseThrow(() -> new UnknownTransactionException(transactionId));
            journal.recordMessage(transactionId, MessageDirection.INBOUND,
                    "authorization.status.request", "acquirer", statusPayload(transactionId), null);
            AuthorizationResponse response = replay(transaction);
            journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                    "authorization.status.response", "acquirer", objectMapper.valueToTree(response), null);
            return response;
        }
    }

    /**
     * Cancels a payment before capture. The issuer call is protected by the reversal journal,
     * so an acquirer retry after a successful reversal does not release the hold twice.
     */
    public AuthorizationResponse reverse(java.util.UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        try (var ignored = TransactionMdc.open(transactionId)) {
            SwitchTransactionEntity transaction = journal.findTransaction(transactionId)
                    .orElseThrow(() -> new UnknownTransactionException(transactionId));
            journal.recordMessage(transactionId, MessageDirection.INBOUND,
                    "reversal.request", "acquirer", statusPayload(transactionId), null);

            if (transaction.getStatus() == TransactionStatus.ANNULEE) {
                AuthorizationResponse response = replay(transaction);
                journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                        "reversal.response", "acquirer", objectMapper.valueToTree(response), null);
                return response;
            }
            if (!isReversibleStatus(transaction.getStatus())) {
                journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                        "reversal.error", "acquirer", errorPayload("INVALID_STATUS_TRANSITION"), null);
                throw new InvalidStatusTransitionException(transactionId, transaction.getStatus());
            }

            IssuerRoute route = binRoutingService.findActiveRouteByIssuerId(transaction.getIssuerId())
                    .orElseThrow(() -> new RestClientException(
                            "No active issuer route for transactionId " + transactionId));
            AuthorizationResponse issuerResponse = reversalService.reverseFromAcquirer(route, transactionId);
            Instant respondedAt = issuerResponse.respondedAt() == null
                    ? Instant.now() : issuerResponse.respondedAt();
            String authorizationCode = issuerResponse.authorizationCode() == null
                    ? transaction.getAuthorizationCode() : issuerResponse.authorizationCode();
            AuthorizationResponse response = new AuthorizationResponse(
                    transactionId, TransactionStatus.ANNULEE, null, authorizationCode,
                    transaction.getPanMasked(), respondedAt);

            journal.completeTransaction(transactionId, TransactionStatus.ANNULEE, null,
                    transaction.getFraudDecision(), authorizationCode, respondedAt);
            journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                    "reversal.response", "acquirer", objectMapper.valueToTree(response), null);
            return response;
        }
    }

    private SwitchTransactionEntity awaitIfInProgress(SwitchTransactionEntity transaction) {
        if (transaction.getResponseAt() == null) {
            LOG.info("duplicate transaction is still processing; waiting for stored response");
            return journal.awaitCompletion(transaction.getTransactionId(),
                    IDEMPOTENCY_WAIT_TIMEOUT, IDEMPOTENCY_POLL_INTERVAL);
        }
        return transaction;
    }

    private boolean isOtpResubmission(SwitchTransactionEntity transaction, AuthorizationRequest request) {
        return request.otp() != null
                && !request.otp().isBlank()
                && transaction.getStatus() == TransactionStatus.OTP_REQUIRED;
    }

    private AuthorizationResponse replay(SwitchTransactionEntity transaction, AuthorizationRequest request) {
        return replay(transaction);
    }

    private AuthorizationResponse replay(SwitchTransactionEntity transaction) {
        Instant responseAt = transaction.getResponseAt() == null
                ? transaction.getRequestAt() : transaction.getResponseAt();
        return new AuthorizationResponse(
                transaction.getTransactionId(), transaction.getStatus(), transaction.getRefusalCode(),
                transaction.getAuthorizationCode(), transaction.getPanMasked(), responseAt);
    }

    private AuthorizationResponse replayAndJournal(SwitchTransactionEntity transaction,
                                                   AuthorizationRequest request) {
        AuthorizationResponse response = replay(transaction, request);
        journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                "authorization.response", "acquirer", objectMapper.valueToTree(response), null);
        return response;
    }

    private void assertSameRequest(SwitchTransactionEntity transaction, String requestFingerprint,
                                   AuthorizationRequest request, String acquirerId,
                                   String bin, String maskedPan) {
        boolean same = transaction.getRequestFingerprint() != null
                ? transaction.getRequestFingerprint().equals(requestFingerprint)
                : transaction.getAmountMinor() == request.amountMinor()
                && Objects.equals(transaction.getCardBin(), bin)
                && Objects.equals(transaction.getPanMasked(), maskedPan)
                && Objects.equals(transaction.getAcquirerId(), acquirerId);
        if (!same) {
            throw new IdempotencyConflictException(request.transactionId());
        }
    }

    private String requestFingerprint(AuthorizationRequest request, String acquirerId) {
        String canonical = String.join("\u001F",
                String.valueOf(request.amountMinor()),
                value(request.currency()),
                panHash(request.pan()),
                value(request.expiry()),
                value(request.cvv()),
                request.channel() == null ? "" : request.channel().name(),
                value(request.merchantId()),
                value(request.merchantCountry()),
                value(acquirerId));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static AuthorizationResponse normalizeResponse(AuthorizationResponse response, String maskedPan) {
        if (response.maskedPan() != null) {
            return response;
        }
        return new AuthorizationResponse(response.transactionId(), response.status(), response.refusalCode(),
                response.authorizationCode(), maskedPan, response.respondedAt());
    }

    private AuthorizationResponse refused(AuthorizationRequest request, RefusalCode refusalCode,
                                           String maskedPan) {
        return new AuthorizationResponse(request.transactionId(), TransactionStatus.REFUSEE,
                refusalCode, null, maskedPan, Instant.now());
    }

    private static int elapsedMs(long started) {
        return (int) Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private ObjectNode safeFraudJournalPayload(FraudEvaluationRequest fraudRequest) {
        ObjectNode safePayload = objectMapper.createObjectNode();
        safePayload.put("transactionId", fraudRequest.transactionId().toString());
        safePayload.put("amountMinor", fraudRequest.amountMinor());
        safePayload.put("currency", fraudRequest.currency());
        safePayload.put("country", fraudRequest.country());
        return safePayload;
    }

    private ObjectNode statusPayload(java.util.UUID transactionId) {
        return objectMapper.createObjectNode().put("transactionId", transactionId.toString());
    }

    private ObjectNode errorPayload(String code) {
        return objectMapper.createObjectNode().put("code", code);
    }

    private boolean isReversibleStatus(TransactionStatus status) {
        return status == TransactionStatus.EN_ATTENTE
                || status == TransactionStatus.OTP_REQUIRED
                || status == TransactionStatus.AUTORISEE;
    }

    private String panHash(String pan) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(panHashKey);
            return HexFormat.of().formatHex(mac.doFinal(pan.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", exception);
        }
    }

    private static SecretKeySpec decodePanHashKey(String encodedKey) {
        try {
            byte[] decodedKey = Base64.getDecoder().decode(encodedKey);
            if (decodedKey.length != 32) {
                throw new IllegalArgumentException("PAN_HASH_KEY must decode to exactly 32 bytes");
            }
            return new SecretKeySpec(decodedKey, "HmacSHA256");
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("PAN_HASH_KEY must be valid Base64 for 32 bytes", exception);
        }
    }
}
