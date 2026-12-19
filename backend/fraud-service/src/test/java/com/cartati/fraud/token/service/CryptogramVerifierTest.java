package com.cartati.fraud.token.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CryptogramVerifierTest {

    private final CryptogramVerifier verifier = new CryptogramVerifier();

    @Test
    void isLowercaseHex64AndDeterministic() {
        String c = CryptogramVerifier.expected("dev", "tok", "n1");
        assertThat(c).matches("^[0-9a-f]{64}$").isEqualTo(CryptogramVerifier.expected("dev", "tok", "n1"));
    }

    @Test
    void changesWithEachInput() {
        String base = CryptogramVerifier.expected("dev", "tok", "n1");
        assertThat(CryptogramVerifier.expected("dev2", "tok", "n1")).isNotEqualTo(base);
        assertThat(CryptogramVerifier.expected("dev", "tok2", "n1")).isNotEqualTo(base);
        assertThat(CryptogramVerifier.expected("dev", "tok", "n2")).isNotEqualTo(base);
    }

    @Test
    void acceptsOnlyTheRightValue() {
        String ok = CryptogramVerifier.expected("dev", "tok", "n1");
        assertThat(verifier.matches("dev", "tok", "n1", ok)).isTrue();
        assertThat(verifier.matches("dev", "tok", "n1", ok.toUpperCase())).isTrue();
        assertThat(verifier.matches("dev", "tok", "n1", "0".repeat(64))).isFalse();
        assertThat(verifier.matches("dev", "tok", "n1", "abc")).isFalse();
    }
}
