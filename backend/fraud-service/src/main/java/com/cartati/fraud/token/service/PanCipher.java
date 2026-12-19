package com.cartati.fraud.token.service;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.cartati.fraud.token.exception.TokenException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM. Stocké : IV (12 octets) + texte chiffré + tag. L'AAD (= le token) lie le chiffré
 * à son token : copier pan_encrypted d'une ligne à l'autre fait échouer le déchiffrement.
 * Sans clé configurée, le module token répond 503 mais fraud-service démarre quand même.
 */
@Component
public class PanCipher {

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;                 // null = module non configuré
    private final SecureRandom random = new SecureRandom();

    public PanCipher(@Value("${cartati.token.encryption-key:}") String base64Key) {
        this.key = parse(base64Key);
    }

    private static SecretKeySpec parse(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) return null;
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("TOKEN_ENCRYPTION_KEY must be base64");
        }
        if (raw.length != 32) {
            throw new IllegalStateException("TOKEN_ENCRYPTION_KEY must be 32 bytes (AES-256)");
        }
        return new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(String pan, String aad) {
        requireConfigured();
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad.getBytes(UTF_8));
            byte[] encrypted = cipher.doFinal(pan.getBytes(UTF_8));
            return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed");
        }
    }

    public String decrypt(byte[] data, String aad) {
        requireConfigured();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, IV_LENGTH));
            cipher.updateAAD(aad.getBytes(UTF_8));
            return new String(cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH), UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("decryption failed");
        }
    }

    private void requireConfigured() {
        if (key == null) throw TokenException.notConfigured();
    }
}
