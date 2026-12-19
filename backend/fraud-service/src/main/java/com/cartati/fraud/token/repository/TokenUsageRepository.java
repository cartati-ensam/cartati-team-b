package com.cartati.fraud.token.repository;

import com.cartati.fraud.token.domain.TokenUsage;
import com.cartati.fraud.token.domain.TokenUsageResult;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TokenUsageRepository extends JpaRepository<TokenUsage, Long> {
    Optional<TokenUsage> findFirstByTransactionIdAndResultOrderByIdAsc(UUID transactionId, TokenUsageResult result);
}
