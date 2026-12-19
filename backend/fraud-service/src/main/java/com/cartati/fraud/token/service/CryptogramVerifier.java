package com.cartati.fraud.token.service;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * cryptogram = HMAC-SHA256(clé = deviceId, message = token + ":" + nonce), hexadécimal minuscule.
 * Règle à communiquer à P6 (le téléphone la calcule). Isolée dans cette classe pour pouvoir la
 * renforcer (clé par token) sans toucher au reste.
 */
@Component
public class CryptogramVerifier {

    public static String expected(String deviceId, String token, String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(deviceId.getBytes(UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((token + ":" + nonce).getBytes(UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable");
        }
    }

    /** Comparaison en temps constant. */
    public boolean matches(String deviceId, String token, String nonce, String cryptogram) {
        return MessageDigest.isEqual(
            expected(deviceId, token, nonce).getBytes(UTF_8),
            cryptogram.toLowerCase(Locale.ROOT).getBytes(UTF_8));
    }
}
