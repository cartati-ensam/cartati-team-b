package com.cartati.fraud.token.service;

import com.cartati.fraud.token.domain.TokenUsage;
import com.cartati.fraud.token.domain.TokenUsageResult;
import com.cartati.fraud.token.repository.TokenUsageRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TokenUsageLogger {

    private final TokenUsageRepository usage;

    public TokenUsageLogger(TokenUsageRepository usage) {
        this.usage = usage;
    }

    /** Transaction à part : le refus est journalisé même si l'appelant lève une exception. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String token, UUID transactionId, TokenUsageResult result) {
        usage.save(new TokenUsage(token, transactionId, result));
    }
}
