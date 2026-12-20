package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.FraudRule;
import com.cartati.fraud.detection.domain.Reason;
import com.cartati.fraud.detection.domain.RuleType;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Plafond sur le total dépensé par une carte (paiements ALLOW) dans une fenêtre glissante. */
@Component
public class CumulativeRuleEvaluator implements RuleEvaluator {

    private final FraudEventRepository events;

    public CumulativeRuleEvaluator(FraudEventRepository events) {
        this.events = events;
    }

    @Override
    public RuleType type() { return RuleType.CUMULATIVE; }

    @Override
    public Optional<Reason> check(FraudRule rule, EvaluationContext ctx) {
        long max = RuleParams.longParam(rule, "maxCumulativeCents");
        long windowMinutes = RuleParams.longParam(rule, "windowMinutes");
        Instant since = ctx.now().minus(Duration.ofMinutes(windowMinutes));
        long already = events.sumAllowedAmountSince(ctx.panHash(), since);
        // "already + amount > max" écrit sans addition : pas de débordement, et un montant seul > max est refusé
        return already > max - ctx.amountCents()
            ? Optional.of(Reason.CUMULATIVE_AMOUNT_EXCEEDED) : Optional.empty();
    }
}
