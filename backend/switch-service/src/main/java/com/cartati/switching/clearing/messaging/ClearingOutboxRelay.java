package com.cartati.switching.clearing.messaging;

import com.cartati.switching.clearing.service.ClearingOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "cartati.clearing.outbox", name = "enabled", havingValue = "true", matchIfMissing = true)
class ClearingOutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(ClearingOutboxRelay.class);

    private final ClearingOutbox outbox;

    ClearingOutboxRelay(ClearingOutbox outbox) {
        this.outbox = outbox;
    }

    @Scheduled(fixedDelayString = "${cartati.clearing.outbox.poll-ms:2000}")
    void tick() {
        try {
            outbox.publishPending();
        } catch (RuntimeException e) {
            log.warn("clearing outbox relay failed cause={}", e.getClass().getSimpleName());
        }
    }
}
