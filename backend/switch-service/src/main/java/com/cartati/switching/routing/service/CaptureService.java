package com.cartati.switching.routing.service;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.exception.InvalidStatusTransitionException;
import com.cartati.switching.routing.exception.UnknownTransactionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Captures an authorized payment in the switch journal; issuer is not called here. */
@Service
public class CaptureService {

    private final TransactionJournalService journal;
    private final ObjectMapper objectMapper;

    public CaptureService(TransactionJournalService journal, ObjectMapper objectMapper) {
        this.journal = journal;
        this.objectMapper = objectMapper;
    }

    public AuthorizationResponse capture(UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        try (var ignored = TransactionMdc.open(transactionId)) {
            if (journal.findTransaction(transactionId).isEmpty()) {
                throw new UnknownTransactionException(transactionId);
            }

            journal.recordMessage(transactionId, MessageDirection.INBOUND,
                    "capture.request", "acquirer", requestPayload(transactionId), null);
            try {
                SwitchTransactionEntity captured = journal.capture(transactionId);
                AuthorizationResponse response = new AuthorizationResponse(
                        captured.getTransactionId(), TransactionStatus.CAPTUREE, null,
                        captured.getAuthorizationCode(), captured.getPanMasked(),
                        captured.getResponseAt() == null ? Instant.now() : captured.getResponseAt());
                journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                        "capture.response", "acquirer", objectMapper.valueToTree(response), null);
                return response;
            } catch (InvalidStatusTransitionException exception) {
                journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                        "capture.error", "acquirer", errorPayload(exception), null);
                throw exception;
            }
        }
    }

    private ObjectNode requestPayload(UUID transactionId) {
        return objectMapper.createObjectNode().put("transactionId", transactionId.toString());
    }

    private ObjectNode errorPayload(InvalidStatusTransitionException exception) {
        return objectMapper.createObjectNode()
                .put("transactionId", exception.getTransactionId().toString())
                .put("code", "INVALID_STATUS_TRANSITION");
    }
}
