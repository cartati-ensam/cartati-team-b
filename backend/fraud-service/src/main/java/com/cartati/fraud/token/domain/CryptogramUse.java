package com.cartati.fraud.token.domain;

import jakarta.persistence.*;
import java.time.Instant;

/** Un nonce consommé. UNIQUE (token, nonce) en base = anti-rejeu. */
@Entity
@Table(name = "cryptograms")
public class CryptogramUse {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private String token;

    @Column(nullable = false, updatable = false)
    private String nonce;

    @Column(name = "used_at", nullable = false, updatable = false)
    private Instant usedAt;

    protected CryptogramUse() {}

    public CryptogramUse(String token, String nonce, Instant usedAt) {
        this.token = token;
        this.nonce = nonce;
        this.usedAt = usedAt;
    }
}
