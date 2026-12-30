package com.cartati.fraud.detection.repository;

import com.cartati.fraud.detection.domain.FraudEvent;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FraudEventRepository extends JpaRepository<FraudEvent, Long> {
    Optional<FraudEvent> findByTransactionId(UUID transactionId);

    // utilise l'index (pan_hash, created_at) de V2
    long countByPanHashAndCreatedAtGreaterThanEqual(String panHash, Instant since);

    /** Moyenne des montants ALLOW d'une carte, en centimes, arrondie par PostgreSQL (jamais de double). */
    @Query(value = """
            SELECT CAST(ROUND(AVG(amount_cents)) AS BIGINT)
            FROM fraud_events
            WHERE pan_hash = :panHash AND decision = 'ALLOW'
            """, nativeQuery = true)
    Long averageAllowedAmount(@Param("panHash") String panHash);

    /** Total des montants ALLOW d'une carte depuis une date. Utilise l'index (pan_hash, created_at). */
    @Query("select coalesce(sum(e.amountCents), 0L) from FraudEvent e "
        + "where e.panHash = :panHash and e.decision = com.cartati.fraud.detection.domain.Decision.ALLOW "
        + "and e.createdAt >= :since")
    long sumAllowedAmountSince(@Param("panHash") String panHash, @Param("since") Instant since);

}
