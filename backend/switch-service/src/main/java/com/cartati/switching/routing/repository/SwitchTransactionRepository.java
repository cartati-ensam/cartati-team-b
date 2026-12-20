package com.cartati.switching.routing.repository;

import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.LockModeType;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransactionEntity, UUID> {

    /** Serializes refunds for one payment so two partial refunds cannot exceed its amount. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from SwitchTransactionEntity t where t.transactionId = :transactionId")
    java.util.Optional<SwitchTransactionEntity> findByIdForUpdate(
            @Param("transactionId") UUID transactionId);

    /**
     * Claims a transaction row without a read-then-insert race. The database decides which
     * concurrent request owns the first processing attempt.
     */
    @Modifying
    @Query(value = """
            INSERT INTO switch_transactions
                (transaction_id, idempotency_key, acquirer_id, issuer_id, amount_cents,
                 card_bin, pan_masked, status, request_fingerprint, request_at, version, created_at)
            VALUES
                (:transactionId, :idempotencyKey, :acquirerId, :issuerId, :amountMinor,
                 :cardBin, :panMasked, 'EN_ATTENTE', :requestFingerprint, :requestAt, 0, :createdAt)
            ON CONFLICT (transaction_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("transactionId") UUID transactionId,
                       @Param("idempotencyKey") String idempotencyKey,
                       @Param("acquirerId") String acquirerId,
                       @Param("issuerId") UUID issuerId,
                       @Param("amountMinor") long amountMinor,
                       @Param("cardBin") String cardBin,
                       @Param("panMasked") String panMasked,
                       @Param("requestFingerprint") String requestFingerprint,
                       @Param("requestAt") Instant requestAt,
                       @Param("createdAt") Instant createdAt);

    /** Atomically captures only an authorized transaction. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE switch_transactions
               SET status = 'CAPTUREE', response_at = :capturedAt, version = version + 1
             WHERE transaction_id = :transactionId
               AND status = 'AUTORISEE'
            """, nativeQuery = true)
    int captureIfAuthorized(@Param("transactionId") UUID transactionId,
                            @Param("capturedAt") Instant capturedAt);

    @Query("""
            select t from SwitchTransactionEntity t
             where (:transactionId is null or t.transactionId = :transactionId)
               and (:status is null or t.status = :status)
             order by t.requestAt desc, t.transactionId desc
            """)
    Page<SwitchTransactionEntity> findJournal(
            @Param("transactionId") UUID transactionId,
            @Param("status") TransactionStatus status,
            Pageable pageable);

    List<SwitchTransactionEntity> findByStatusAndResponseAtGreaterThanEqualAndResponseAtLessThanOrderByResponseAtAsc(
            TransactionStatus status, Instant fromInclusive, Instant toExclusive);
}
