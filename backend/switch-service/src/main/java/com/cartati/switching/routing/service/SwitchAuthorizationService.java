package com.cartati.switching.routing.service;

import com.cartati.common.card.PanMasking;
import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.client.FraudClient;
import com.cartati.switching.routing.client.IssuerClient;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.dto.FraudEvaluationRequest;
import com.cartati.switching.routing.dto.FraudEvaluationResponse;
import com.cartati.switching.routing.exception.UnknownBinException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/** Orchestrates the first synchronous authorization path of the routing module. */
@Service
public class SwitchAuthorizationService {

    private static final Logger LOG = LoggerFactory.getLogger(SwitchAuthorizationService.class);
    private static final String DEFAULT_ACQUIRER = "acquirer-service";

    private final BinRoutingService binRoutingService;
    private final FraudClient fraudClient;
    private final IssuerClient issuerClient;
    private final TransactionJournalService journal;
    private final ObjectMapper objectMapper;

    public SwitchAuthorizationService(BinRoutingService binRoutingService,
                                       FraudClient fraudClient,
                                       IssuerClient issuerClient,
                                       TransactionJournalService journal,
                                       ObjectMapper objectMapper) {
        this.binRoutingService = binRoutingService;
        this.fraudClient = fraudClient;
        this.issuerClient = issuerClient;
        this.journal = journal;
        this.objectMapper = objectMapper;
    }

    public AuthorizationResponse authorize(AuthorizationRequest request, String acquirerId) {
        Objects.requireNonNull(request, "request");
        String effectiveAcquirer = acquirerId == null || acquirerId.isBlank()
                ? DEFAULT_ACQUIRER : acquirerId;

        try (var ignored = TransactionMdc.open(request.transactionId())) {
            String bin = request.pan().substring(0, 6);
            String maskedPan = PanMasking.mask(request.pan());
            IssuerRoute route;
            try {
                route = binRoutingService.route(bin);
            } catch (UnknownBinException exception) {
                // There is no issuer before routing. V3 keeps this refusal journalable with
                // a null issuer_id instead of inventing a technical issuer row.
                LOG.info("no issuer route for BIN; refusing and journaling transaction");
                journal.openTransaction(
                        request.transactionId(), request.transactionId().toString(), effectiveAcquirer,
                        null, request.amountMinor(), bin, maskedPan);
                journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                        "authorization.request", "acquirer", objectMapper.valueToTree(request), null);
                AuthorizationResponse response = refused(request, RefusalCode.CARTE_INCONNUE, maskedPan);
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "authorization.response", "acquirer", objectMapper.valueToTree(response), null);
                journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                        RefusalCode.CARTE_INCONNUE, null, response.respondedAt());
                return response;
            }

            var transaction = journal.openTransaction(
                    request.transactionId(), request.transactionId().toString(), effectiveAcquirer,
                    route.issuerId(), request.amountMinor(), bin, maskedPan);
            journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                    "authorization.request", "acquirer", objectMapper.valueToTree(request), null);

            boolean otpResubmission = request.otp() != null
                    && transaction.getStatus() == TransactionStatus.OTP_REQUIRED;
            String fraudDecision = transaction.getFraudDecision();

            if (!otpResubmission) {
                FraudEvaluationRequest fraudRequest = new FraudEvaluationRequest(
                        request.transactionId(), panHash(request.pan()), request.amountMinor(),
                        request.currency(), request.merchantCountry());
                long fraudStarted = System.nanoTime();
                journal.recordMessage(request.transactionId(), MessageDirection.OUTBOUND,
                        "fraud.evaluate.request", "fraud", objectMapper.valueToTree(fraudRequest), null);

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
            } catch (RestClientException exception) {
                // Automatic reversal belongs to the dedicated timeout/reversal work. This
                // first CFL-68 slice returns the contract's safe refusal for an unavailable issuer.
                LOG.warn("issuer-service unavailable; refusing transaction");
                journal.completeTransaction(request.transactionId(), TransactionStatus.REFUSEE,
                        RefusalCode.BANQUE_INDISPONIBLE, fraudDecision, Instant.now());
                return refused(request, RefusalCode.BANQUE_INDISPONIBLE, maskedPan);
            }
            journal.recordMessage(request.transactionId(), MessageDirection.INBOUND,
                    "authorization.response", "issuer", objectMapper.valueToTree(issuerResponse),
                    elapsedMs(issuerStarted));

            journal.completeTransaction(request.transactionId(), issuerResponse.status(),
                    issuerResponse.refusalCode(), fraudDecision, issuerResponse.respondedAt());
            return issuerResponse;
        }
    }

    private AuthorizationResponse refused(AuthorizationRequest request, RefusalCode refusalCode,
                                           String maskedPan) {
        return new AuthorizationResponse(request.transactionId(), TransactionStatus.REFUSEE,
                refusalCode, null, maskedPan, Instant.now());
    }

    private static int elapsedMs(long started) {
        return (int) Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private static String panHash(String pan) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(pan.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
