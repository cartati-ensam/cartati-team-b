package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.Decision;
import com.cartati.fraud.detection.domain.FraudEvent;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FraudEventWriter {

    private final FraudEventRepository events;
    private final CardProfileRepository profiles;

    public FraudEventWriter(FraudEventRepository events, CardProfileRepository profiles) {
        this.events = events;
        this.profiles = profiles;
    }

    /** Événement + profil dans UNE transaction : si le doublon est rejeté, le profil n'est pas modifié. */
    @Transactional
    public FraudEvent save(FraudEvent event) {
        FraudEvent saved = events.saveAndFlush(event);       // la violation UNIQUE remonte ici
        if (saved.getDecision() == Decision.ALLOW) {
            Double avg = events.averageAllowedAmount(saved.getPanHash());
            long avgCents = (avg == null) ? saved.getAmountCents() : Math.round(avg);
            profiles.upsert(saved.getPanHash(), saved.getCountry(), avgCents);
        }
        return saved;
    }
}
