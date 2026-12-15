package com.cartati.fraud.service;

import com.cartati.fraud.domain.FraudEvent;
import com.cartati.fraud.repository.FraudEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FraudEventWriter {

    private final FraudEventRepository events;

    public FraudEventWriter(FraudEventRepository events) {
        this.events = events;
    }

    @Transactional
    public FraudEvent save(FraudEvent event) {
        return events.saveAndFlush(event);   // flush : la violation UNIQUE remonte ici
    }
}
