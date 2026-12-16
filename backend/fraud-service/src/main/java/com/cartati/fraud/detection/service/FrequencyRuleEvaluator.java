package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class FrequencyRuleEvaluator implements RuleEvaluator {

    private final FraudEventRepository events;

    public FrequencyRuleEvaluator(FraudEventRepository events) {
        this.events = events;
    }

    @Override
    public RuleType type() { return RuleType.FREQUENCY; }

    @Override
    public Optional<Reason> check(FraudRule rule, EvaluationContext ctx) {
        int maxCount = intParam(rule, "maxCount");
        int windowMinutes = intParam(rule, "windowMinutes");
        Instant since = ctx.now().minus(Duration.ofMinutes(windowMinutes));
        long previous = events.countByPanHashAndCreatedAtGreaterThanEqual(ctx.panHash(), since);
        // "maxCount" tentatives sont permises dans la fenêtre ; la suivante est refusée
        return previous >= maxCount ? Optional.of(Reason.FREQUENCY_EXCEEDED) : Optional.empty();
    }

    static int intParam(FraudRule rule, String name) {
        Object v = rule.getParams().get(name);
        if (!(v instanceof Number n)) {
            throw new IllegalStateException("Rule " + rule.getCode() + ": missing numeric param " + name);
        }
        return n.intValue();
    }
}
