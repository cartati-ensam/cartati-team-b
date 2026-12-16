package com.cartati.fraud.detection.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "card_profiles")
public class CardProfile {

    @Id
    @Column(name = "pan_hash")
    private String panHash;

    @Column(name = "home_country", nullable = false)
    private String homeCountry;

    @Column(name = "avg_amount_cents", nullable = false)
    private long avgAmountCents;

    protected CardProfile() {}

    public String getPanHash() { return panHash; }
    public String getHomeCountry() { return homeCountry; }
    public long getAvgAmountCents() { return avgAmountCents; }
}
