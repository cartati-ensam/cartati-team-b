package com.cartati.fraud.token.exception;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Erreur métier du module token. Le message est le "detail" du Problem : jamais de PAN dedans. */
public class TokenException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String title;
    private final UUID transactionId;

    private TokenException(HttpStatus status, String code, String title, String detail, UUID transactionId) {
        super(detail);
        this.status = status;
        this.code = code;
        this.title = title;
        this.transactionId = transactionId;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public String title() { return title; }
    public UUID transactionId() { return transactionId; }

    public static TokenException unknownToken(UUID tx) {
        return new TokenException(HttpStatus.NOT_FOUND, "TOKEN_UNKNOWN", "Token inconnu", "unknown token", tx);
    }
    public static TokenException invalidCryptogram(UUID tx) {
        return new TokenException(HttpStatus.UNPROCESSABLE_ENTITY, "CRYPTOGRAM_INVALID", "Cryptogramme invalide", "invalid cryptogram", tx);
    }
    public static TokenException replayed(UUID tx) {
        return new TokenException(HttpStatus.CONFLICT, "CRYPTOGRAM_REPLAYED", "Cryptogramme déjà utilisé", "cryptogram already used", tx);
    }
    public static TokenException revoked(UUID tx) {
        return new TokenException(HttpStatus.UNPROCESSABLE_ENTITY, "TOKEN_REVOKED", "Token révoqué", "token revoked", tx);
    }
    public static TokenException expired(UUID tx) {
        return new TokenException(HttpStatus.UNPROCESSABLE_ENTITY, "TOKEN_EXPIRED", "Token expiré", "token expired", tx);
    }
    public static TokenException idempotencyConflict(UUID tx) {
        return new TokenException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
            "Identifiant déjà utilisé avec un autre token", "transactionId already used with another token", tx);
    }
    public static TokenException notConfigured() {
        return new TokenException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
            "Module token indisponible", "token module is not configured", null);
    }
}
