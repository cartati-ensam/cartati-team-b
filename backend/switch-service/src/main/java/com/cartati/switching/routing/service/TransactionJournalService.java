package com.cartati.switching.routing.service;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.SwitchMessageEntity;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.dto.FaultType;
import com.cartati.switching.routing.dto.JournalLine;
import com.cartati.switching.routing.dto.JournalPage;
import com.cartati.switching.routing.exception.InvalidStatusTransitionException;
import com.cartati.switching.routing.exception.UnknownTransactionException;
import com.cartati.switching.routing.repository.ReversalRepository;
import com.cartati.switching.routing.repository.SwitchMessageRepository;
import com.cartati.switching.routing.repository.SwitchTransactionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class TransactionJournalService {

    private static final Logger LOG = LoggerFactory.getLogger(TransactionJournalService.class);

    private final SwitchTransactionRepository transactionRepository;
    private final SwitchMessageRepository messageRepository;
    private final ReversalRepository reversalRepository;
    private final MaskedPayloadFactory maskedPayloadFactory;

    @PersistenceContext
    private EntityManager entityManager;

    public TransactionJournalService(SwitchTransactionRepository transactionRepository,
                                     SwitchMessageRepository messageRepository,
                                     ReversalRepository reversalRepository,
                                     MaskedPayloadFactory maskedPayloadFactory) {
        this.transactionRepository = transactionRepository;
        this.messageRepository = messageRepository;
        this.reversalRepository = reversalRepository;
        this.maskedPayloadFactory = maskedPayloadFactory;
    }

    public record OpenedTransaction(SwitchTransactionEntity transaction, boolean created) {
    }

    @Transactional
    public SwitchTransactionEntity openTransaction(UUID transactionId, String idempotencyKey,
                                                    String acquirerId, UUID issuerId,
                                                    long amountMinor, String cardBin,
                                                    String panMasked) {
        return openOrGetTransaction(transactionId, idempotencyKey, acquirerId, issuerId,
                amountMinor, cardBin, panMasked, null).transaction();
    }

    /**
     * Atomically opens the transaction or returns the row claimed by a concurrent request.
     * The database insert is deliberately idempotent: two switch instances cannot both become
     * the owner of the downstream authorization.
     */
    @Transactional
    public OpenedTransaction openOrGetTransaction(UUID transactionId, String idempotencyKey,
                                                   String acquirerId, UUID issuerId,
                                                   long amountMinor, String cardBin,
                                                   String panMasked, String requestFingerprint) {
        Objects.requireNonNull(transactionId, "transactionId");
        Instant now = Instant.now();
        try (var ignored = TransactionMdc.open(transactionId)) {
            var existing = transactionRepository.findById(transactionId);
            if (existing.isPresent()) {
                LOG.info("switch transaction already opened; reusing transactionId");
                return new OpenedTransaction(existing.get(), false);
            }
            int inserted = transactionRepository.insertIfAbsent(
                    transactionId, idempotencyKey, acquirerId, issuerId, amountMinor,
                    cardBin, panMasked, requestFingerprint, now, now);
            SwitchTransactionEntity saved = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Transaction row disappeared after idempotent insert"));
            if (inserted == 1) {
                LOG.info("switch transaction opened status={} acquirerId={}",
                        TransactionStatus.EN_ATTENTE, acquirerId);
            } else {
                LOG.info("switch transaction claimed by a concurrent request; reusing transactionId");
            }
            return new OpenedTransaction(saved, inserted == 1);
        }
    }

    @Transactional(readOnly = true)
    public java.util.Optional<SwitchTransactionEntity> findTransaction(UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        return transactionRepository.findById(transactionId);
    }

    @Transactional
    public void updateCurrency(UUID transactionId, String currency) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(currency, "currency");
        SwitchTransactionEntity transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new UnknownTransactionException(transactionId));
        transaction.setCurrency(currency);
        transactionRepository.save(transaction);
    }

    /** Returns the safe, paginated read model used by the teacher administration page. */
    @Transactional(readOnly = true)
    public JournalPage findJournal(UUID transactionId, TransactionStatus status, Pageable pageable) {
        Page<SwitchTransactionEntity> transactions = transactionRepository.findJournal(
                transactionId, status, pageable);
        List<JournalLine> content = transactions.getContent().stream()
                .map(this::toJournalLine)
                .toList();
        return new JournalPage(content, transactions.getNumber(), transactions.getSize(),
                transactions.getTotalElements(), transactions.getTotalPages());
    }

    /** Locks the payment row while a refund checks the captured amount and routes the call. */
    @Transactional
    public java.util.Optional<SwitchTransactionEntity> findTransactionForUpdate(UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        return transactionRepository.findByIdForUpdate(transactionId);
    }

    /**
     * Atomically marks an authorized payment as captured. A retry after the first successful
     * update reads the already-captured row and returns it unchanged.
     */
    @Transactional
    public SwitchTransactionEntity capture(UUID transactionId) {
        Objects.requireNonNull(transactionId, "transactionId");
        SwitchTransactionEntity current = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new UnknownTransactionException(transactionId));
        if (current.getStatus() == TransactionStatus.CAPTUREE) {
            return current;
        }
        if (current.getStatus() != TransactionStatus.AUTORISEE) {
            throw new InvalidStatusTransitionException(transactionId, current.getStatus());
        }

        Instant capturedAt = Instant.now();
        int updated = transactionRepository.captureIfAuthorized(transactionId, capturedAt);
        if (updated == 0) {
            SwitchTransactionEntity afterConcurrentUpdate = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new UnknownTransactionException(transactionId));
            if (afterConcurrentUpdate.getStatus() == TransactionStatus.CAPTUREE) {
                return afterConcurrentUpdate;
            }
            throw new InvalidStatusTransitionException(transactionId, afterConcurrentUpdate.getStatus());
        }
        return transactionRepository.findById(transactionId)
                .orElseThrow(() -> new UnknownTransactionException(transactionId));
    }

    /** Read model exposed to the clearing module through routing's service package. */
    public record CapturedTransaction(UUID transactionId, String acquirerId, UUID issuerId,
                                      long amountMinor, String cardBin, String panMasked,
                                      Instant capturedAt) {
    }

    @Transactional(readOnly = true)
    public List<CapturedTransaction> findCapturedTransactions(LocalDate businessDate) {
        Objects.requireNonNull(businessDate, "businessDate");
        Instant fromInclusive = businessDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = businessDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return transactionRepository
                .findByStatusAndResponseAtGreaterThanEqualAndResponseAtLessThanOrderByResponseAtAsc(
                        TransactionStatus.CAPTUREE, fromInclusive, toExclusive)
                .stream()
                .map(transaction -> new CapturedTransaction(
                        transaction.getTransactionId(), transaction.getAcquirerId(),
                        transaction.getIssuerId(), transaction.getAmountMinor(),
                        transaction.getCardBin(), transaction.getPanMasked(),
                        transaction.getResponseAt()))
                .toList();
    }

    /** Waits for the first request to publish its stored response, without calling downstream again. */
    public SwitchTransactionEntity awaitCompletion(UUID transactionId, Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        Instant deadline = Instant.now().plus(timeout);
        entityManager.clear();
        SwitchTransactionEntity current = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown transactionId"));
        while (current.getResponseAt() == null && Instant.now().isBefore(deadline)) {
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return current;
            }
            entityManager.clear();
            current = transactionRepository.findById(transactionId)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown transactionId"));
        }
        return current;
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

    private JournalLine toJournalLine(SwitchTransactionEntity transaction) {
        List<SwitchMessageEntity> messages = messageRepository
                .findByTransactionIdOrderByCreatedAtAsc(transaction.getTransactionId());
        Integer issuerLatency = messages.stream()
                .filter(message -> message.getDirection() == MessageDirection.INBOUND)
                .filter(message -> "issuer".equals(message.getPeer()))
                .filter(message -> "authorization.response".equals(message.getMessageType()))
                .map(SwitchMessageEntity::getLatencyMs)
                .filter(Objects::nonNull)
                .reduce((first, second) -> second)
                .orElse(null);
        FaultType fault = messages.stream()
                .filter(message -> "fault.applied".equals(message.getMessageType()))
                .map(SwitchMessageEntity::getPayloadMasked)
                .map(payload -> payload.path("fault").asText(null))
                .filter(Objects::nonNull)
                .map(this::parseFaultType)
                .filter(Objects::nonNull)
                .reduce((first, second) -> second)
                .orElse(null);
        boolean reversalSent = reversalRepository.existsByTransactionId(transaction.getTransactionId())
                || messages.stream().anyMatch(message ->
                message.getDirection() == MessageDirection.OUTBOUND
                        && message.getMessageType().startsWith("reversal."));
        return new JournalLine(
                transaction.getTransactionId(),
                transaction.getPanMasked(),
                null,
                transaction.getAmountMinor(),
                transaction.getCurrency(),
                transaction.getStatus(),
                transaction.getRefusalCode(),
                transaction.getFraudDecision(),
                issuerLatency,
                reversalSent,
                fault,
                transaction.getRequestAt());
    }

    private FaultType parseFaultType(String value) {
        try {
            return FaultType.valueOf(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    @Transactional
    public SwitchTransactionEntity completeTransaction(UUID transactionId,
                                                        TransactionStatus status,
                                                        com.cartati.common.status.RefusalCode refusalCode,
                                                        String fraudDecision,
                                                        Instant responseAt) {
        return completeTransaction(transactionId, status, refusalCode, fraudDecision, null, responseAt);
    }

    @Transactional
    public SwitchTransactionEntity completeTransaction(UUID transactionId,
                                                        TransactionStatus status,
                                                        com.cartati.common.status.RefusalCode refusalCode,
                                                        String fraudDecision,
                                                        String authorizationCode,
                                                        Instant responseAt) {
        SwitchTransactionEntity transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown transactionId"));
        transaction.setStatus(status);
        transaction.setRefusalCode(refusalCode);
        transaction.setFraudDecision(fraudDecision);
        transaction.setAuthorizationCode(authorizationCode);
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
