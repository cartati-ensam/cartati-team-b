package com.cartati.fraud.token.service;

import com.cartati.fraud.token.domain.TokenUsage;
import com.cartati.fraud.token.domain.TokenUsageResult;
import com.cartati.fraud.token.repository.CryptogramUseRepository;
import com.cartati.fraud.token.repository.TokenUsageRepository;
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
     * Consomme le nonce ET écrit le SUCCESS dans la même transaction.
     * @return true si c'est le premier usage de (token, nonce), false si c'est un rejeu (rien n'est écrit)
     */
    @Transactional
    public boolean consume(String token, String nonce, UUID transactionId) {
        if (cryptograms.insertIfAbsent(token, nonce) == 0) {
            return false;
        }
        usage.save(new TokenUsage(token, transactionId, TokenUsageResult.SUCCESS));
        return true;
    }
}
