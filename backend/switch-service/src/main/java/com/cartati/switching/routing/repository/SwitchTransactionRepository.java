package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransactionEntity, UUID> {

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
}
