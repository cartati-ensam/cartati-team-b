package com.cartati.switching.routing.service;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.SwitchMessageEntity;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.repository.SwitchMessageRepository;
import com.cartati.switching.routing.repository.SwitchTransactionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class TransactionJournalService {

    private static final Logger LOG = LoggerFactory.getLogger(TransactionJournalService.class);

    private final SwitchTransactionRepository transactionRepository;
    private final SwitchMessageRepository messageRepository;
    private final MaskedPayloadFactory maskedPayloadFactory;

    public TransactionJournalService(SwitchTransactionRepository transactionRepository,
                                     SwitchMessageRepository messageRepository,
                                     MaskedPayloadFactory maskedPayloadFactory) {
        this.transactionRepository = transactionRepository;
        this.messageRepository = messageRepository;
        this.maskedPayloadFactory = maskedPayloadFactory;
    }

    @Transactional
    public SwitchTransactionEntity openTransaction(UUID transactionId, String idempotencyKey,
                                                    String acquirerId, UUID issuerId,
                                                    long amountMinor, String cardBin,
                                                    String panMasked) {
        Objects.requireNonNull(transactionId, "transactionId");
        Instant now = Instant.now();
        try (var ignored = TransactionMdc.open(transactionId)) {
            var existing = transactionRepository.findById(transactionId);
            if (existing.isPresent()) {
                LOG.info("switch transaction already opened; reusing transactionId");
                return existing.get();
            }
            SwitchTransactionEntity transaction = new SwitchTransactionEntity(
                    transactionId, idempotencyKey, acquirerId, issuerId, amountMinor,
                    cardBin, panMasked, now, now);
            SwitchTransactionEntity saved = transactionRepository.save(transaction);
            LOG.info("switch transaction opened status={} acquirerId={}",
                    TransactionStatus.EN_ATTENTE, acquirerId);
            return saved;
        }
    }

    @Transactional
    public SwitchMessageEntity recordMessage(UUID transactionId, MessageDirection direction,
                                              String messageType, String peer, JsonNode payload,
                                              Integer latencyMs) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(direction, "direction");
        if (latencyMs != null && latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs must be non-negative");
        }
        transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown transactionId"));

        try (var ignored = TransactionMdc.open(transactionId)) {
            SwitchMessageEntity message = new SwitchMessageEntity(
                    UUID.randomUUID(), transactionId, direction, messageType, peer,
                    maskedPayloadFactory.mask(payload), latencyMs, Instant.now());
            SwitchMessageEntity saved = messageRepository.save(message);
            LOG.info("switch message recorded direction={} peer={} type={} latencyMs={}",
                    direction, peer, messageType, latencyMs);
            return saved;
        }
    }

    @Transactional
    public SwitchTransactionEntity completeTransaction(UUID transactionId,
                                                        TransactionStatus status,
                                                        com.cartati.common.status.RefusalCode refusalCode,
                                                        String fraudDecision,
                                                        Instant responseAt) {
        SwitchTransactionEntity transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown transactionId"));
        transaction.setStatus(status);
        transaction.setRefusalCode(refusalCode);
        transaction.setFraudDecision(fraudDecision);
        transaction.setResponseAt(responseAt);
        try (var ignored = TransactionMdc.open(transactionId)) {
            return transactionRepository.save(transaction);
        }
    }

    @Transactional(readOnly = true)
    public List<SwitchMessageEntity> findMessages(UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        return messageRepository.findByTransactionIdOrderByCreatedAtAsc(transactionId);
    }
}
