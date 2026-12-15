package com.cartati.fraud.repository;

import com.cartati.fraud.domain.FraudEvent;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudEventRepository extends JpaRepository<FraudEvent, Long> {
    Optional<FraudEvent> findByTransactionId(UUID transactionId);

    // utilise l'index (pan_hash, created_at) de V2
    long countByPanHashAndCreatedAtGreaterThanEqual(String panHash, Instant since);
}
