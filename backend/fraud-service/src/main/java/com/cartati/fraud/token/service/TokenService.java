package com.cartati.fraud.token.service;

import com.cartati.fraud.token.domain.Token;
import com.cartati.fraud.token.dto.TokenCreateRequest;
import com.cartati.fraud.token.dto.TokenCreateResponse;
import com.cartati.fraud.token.exception.TokenException;
import com.cartati.fraud.token.repository.TokenRepository;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TokenRepository tokens;
    private final PanCipher cipher;
    private final long ttlDays;

    public TokenService(TokenRepository tokens, PanCipher cipher,
                        @Value("${cartati.token.ttl-days:365}") long ttlDays) {
        this.tokens = tokens;
        this.cipher = cipher;
        this.ttlDays = ttlDays;
    }

    /** cardId est validé mais pas stocké : card-service garde le lien carte/token (wallet_provisions.token_ref). */
    @Transactional
    public TokenCreateResponse create(TokenCreateRequest request) {
        String token = newToken();
        byte[] encrypted = cipher.encrypt(request.pan(), token);
        Instant expiresAt = Instant.now().plus(Duration.ofDays(ttlDays));
        tokens.save(new Token(token, encrypted, request.issuerId(), request.deviceId(), expiresAt));
        log.info("token created issuer={}", request.issuerId());     // jamais le PAN
        return new TokenCreateResponse(token, expiresAt);
    }

    /** Idempotent : un token déjà révoqué répond aussi 204. */
    @Transactional
    public void revoke(String token) {
        Token t = tokens.findById(token).orElseThrow(() -> TokenException.unknownToken(null));
        t.revoke();
        log.info("token revoked");
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);     // 43 caractères
    }
}
