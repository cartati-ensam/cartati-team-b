package com.cartati.switching.clearing.service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Génère la veille (UTC) à 00:05 : la journée est finie, aucune capture ne peut plus manquer. */
@Component
@ConditionalOnProperty(prefix = "cartati.clearing.schedule", name = "enabled", havingValue = "true")
class ClearingScheduler {

    private static final Logger log = LoggerFactory.getLogger(ClearingScheduler.class);

    private final ClearingService clearing;

    ClearingScheduler(ClearingService clearing) {
        this.clearing = clearing;
    }

    @Scheduled(cron = "${cartati.clearing.schedule.cron:0 5 0 * * *}", zone = "UTC")
    void generateYesterday() {
        LocalDate day = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        try {
            clearing.generate(day);
        } catch (RuntimeException e) {
            log.error("clearing generation failed date={} cause={}", day, e.getClass().getSimpleName());
        }
    }
}
