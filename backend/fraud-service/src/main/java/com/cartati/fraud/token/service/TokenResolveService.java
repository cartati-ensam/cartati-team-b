package com.cartati.fraud.token.service;

import com.cartati.fraud.token.domain.Token;
import com.cartati.fraud.token.domain.TokenStatus;
import com.cartati.fraud.token.domain.TokenUsage;
import com.cartati.fraud.token.domain.TokenUsageResult;
import com.cartati.fraud.token.dto.TokenResolveRequest;
import com.cartati.fraud.token.dto.TokenResolveResponse;
import com.cartati.fraud.token.exception.TokenException;
import com.cartati.fraud.token.repository.TokenRepository;
import com.cartati.fraud.token.repository.TokenUsageRepository;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Pas de @Transactional ici : chaque écriture passe par un autre bean (TokenConsumption, TokenUsageLogger). */
@Service
public class TokenResolveService {

    private static final Logger log = LoggerFactory.getLogger(TokenResolveService.class);

    private final TokenRepository tokens;
    private final TokenUsageRepository usage;
    private final CryptogramVerifier verifier;
    private final PanCipher cipher;
    private final TokenConsumption consumption;
    private final TokenUsageLogger logger;

    public TokenResolveService(TokenRepository tokens, TokenUsageRepository usage, CryptogramVerifier verifier,
                               PanCipher cipher, TokenConsumption consumption, TokenUsageLogger logger) {
        this.tokens = tokens;
        this.usage = usage;
        this.verifier = verifier;
        this.cipher = cipher;
        this.consumption = consumption;
        this.logger = logger;
    }

    public TokenResolveResponse resolve(TokenResolveRequest req) {
        UUID tx = req.transactionId();

        // 1. le token existe-t-il ?
        Token token = tokens.findById(req.token()).orElse(null);
        if (token == null) {
            refuse(req.token(), tx, TokenUsageResult.UNKNOWN_TOKEN);
            throw TokenException.unknownToken(tx);
        }

        // 2. cryptogramme valide ? Avant de consommer le nonce : un faux cryptogramme ne "brûle" rien
        if (!verifier.matches(token.getDeviceId(), req.token(), req.nonce(), req.cryptogram())) {
            refuse(req.token(), tx, TokenUsageResult.INVALID_CRYPTOGRAM);
            throw TokenException.invalidCryptogram(tx);
        }

        // 3. même paiement rejoué par le switch après un timeout : même réponse, pas une erreur
        Optional<TokenUsage> done = usage.findFirstByTransactionIdAndResultOrderByIdAsc(tx, TokenUsageResult.SUCCESS);
        if (done.isPresent()) {
            return sameAnswer(done.get(), token, tx);
        }

        // 4. état du token
        if (token.getStatus() == TokenStatus.REVOKED) {
            refuse(req.token(), tx, TokenUsageResult.REVOKED);
            throw TokenException.revoked(tx);
        }
        if (token.getStatus() == TokenStatus.EXPIRED || !token.getExpiresAt().isAfter(Instant.now())) {
            refuse(req.token(), tx, TokenUsageResult.EXPIRED);
            throw TokenException.expired(tx);
        }

        // 5. déchiffrer AVANT de consommer le nonce : un échec technique ne brûle pas le cryptogramme
        String pan = cipher.decrypt(token.getPanEncrypted(), token.getToken());

        // 6. consommer le nonce : la base garantit l'anti-rejeu
        try {
            consumption.consume(token.getToken(), req.nonce(), tx);
        } catch (DataIntegrityViolationException e) {
            if (!isNonceViolation(e)) throw e;
            // deux requêtes simultanées du MÊME paiement : la gagnante a déjà commité son SUCCESS
            Optional<TokenUsage> winner = usage.findFirstByTransactionIdAndResultOrderByIdAsc(tx, TokenUsageResult.SUCCESS);
            if (winner.isPresent() && winner.get().getToken().equals(token.getToken())) {
                return new TokenResolveResponse(tx, pan, token.getIssuerId());
            }
            refuse(req.token(), tx, TokenUsageResult.REPLAY);
            throw TokenException.replayed(tx);
        }

        log.info("token resolved txn={} issuer={}", tx, token.getIssuerId());      // jamais le PAN
        return new TokenResolveResponse(tx, pan, token.getIssuerId());
    }

    private TokenResolveResponse sameAnswer(TokenUsage done, Token token, UUID tx) {
        if (!done.getToken().equals(token.getToken())) {
            throw TokenException.idempotencyConflict(tx);
        }
        return new TokenResolveResponse(tx, cipher.decrypt(token.getPanEncrypted(), token.getToken()), token.getIssuerId());
    }

    private static boolean isNonceViolation(DataIntegrityViolationException e) {
        String msg = NestedExceptionUtils.getMostSpecificCause(e).getMessage();
        return msg != null && msg.toLowerCase(Locale.ROOT).contains("cryptogram");
    }

    /** Le journal ne doit jamais masquer l'erreur métier : s'il échoue, on le signale et on continue. */
    private void refuse(String token, UUID tx, TokenUsageResult result) {
        log.warn("token refused txn={} result={}", tx, result);
        try {
            logger.log(token, tx, result);
        } catch (RuntimeException e) {
            log.warn("token usage log failed cause={}", e.getClass().getSimpleName());
        }
    }
}
