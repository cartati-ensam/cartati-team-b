package com.cartati.fraud.token.service;

import com.cartati.fraud.token.domain.CryptogramUse;
import com.cartati.fraud.token.domain.TokenUsage;
import com.cartati.fraud.token.domain.TokenUsageResult;
import com.cartati.fraud.token.repository.CryptogramUseRepository;
import com.cartati.fraud.token.repository.TokenUsageRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TokenConsumption {

    private final CryptogramUseRepository cryptograms;
    private final TokenUsageRepository usage;

    public TokenConsumption(CryptogramUseRepository cryptograms, TokenUsageRepository usage) {
        this.cryptograms = cryptograms;
        this.usage = usage;
    }

    /**
     * Consomme le nonce ET écrit le SUCCESS dans la même transaction. La contrainte UNIQUE (token, nonce)
     * tranche si deux requêtes arrivent en même temps : la perdante reçoit DataIntegrityViolationException.
     */
    @Transactional
    public void consume(String token, String nonce, UUID transactionId) {
        cryptograms.saveAndFlush(new CryptogramUse(token, nonce, Instant.now()));
        usage.save(new TokenUsage(token, transactionId, TokenUsageResult.SUCCESS));
    }
}
