package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class CountryRuleEvaluator implements RuleEvaluator {

    private final CardProfileRepository profiles;

    public CountryRuleEvaluator(CardProfileRepository profiles) {
        this.profiles = profiles;
    }

    @Override
    public RuleType type() { return RuleType.COUNTRY; }

    @Override
    public Optional<Reason> check(FraudRule rule, EvaluationContext ctx) {
        List<String> allowed = RuleParams.stringList(rule, "allowedCountries");
        return profiles.findById(ctx.panHash())
            .filter(p -> !p.getHomeCountry().equals(ctx.country()))
            .filter(p -> !allowed.contains(ctx.country()))
            .map(p -> Reason.COUNTRY_MISMATCH);
    }
}
