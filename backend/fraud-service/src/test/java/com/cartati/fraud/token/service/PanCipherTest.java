package com.cartati.fraud.token.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cartati.fraud.token.exception.TokenException;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class PanCipherTest {

    private static String key(int fill) {
        byte[] k = new byte[32];
        Arrays.fill(k, (byte) fill);
        return Base64.getEncoder().encodeToString(k);
    }

    private final PanCipher cipher = new PanCipher(key(1));

    @Test
    void roundTrip() {
        assertThat(cipher.decrypt(cipher.encrypt("4970100000001234", "tok"), "tok")).isEqualTo("4970100000001234");
    }

    @Test
    void ciphertextDiffersEachTimeAndHidesThePan() {
        byte[] a = cipher.encrypt("4970100000001234", "tok");
        byte[] b = cipher.encrypt("4970100000001234", "tok");
        assertThat(a).isNotEqualTo(b);                       // IV aléatoire
        assertThat(new String(a, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("4970100000001234");
    }

    @Test
    void ciphertextIsBoundToItsToken() {
        byte[] enc = cipher.encrypt("4970100000001234", "tok-a");
        assertThatThrownBy(() -> cipher.decrypt(enc, "tok-b")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void wrongKeyFails() {
        byte[] enc = cipher.encrypt("4970100000001234", "tok");
        assertThatThrownBy(() -> new PanCipher(key(2)).decrypt(enc, "tok")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void badKeyIsRejectedAtStartup() {
        assertThatThrownBy(() -> new PanCipher("not-base64!!")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PanCipher(Base64.getEncoder().encodeToString(new byte[16])))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutKeyTheModuleRefusesInsteadOfCrashing() {
        assertThatThrownBy(() -> new PanCipher("").encrypt("4970100000001234", "tok"))
            .isInstanceOf(TokenException.class);
    }
}
