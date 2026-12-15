package com.cartati.fraud.service;

import com.cartati.fraud.domain.*;
import com.cartati.fraud.repository.CardProfileRepository;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class AmountRuleEvaluator implements RuleEvaluator {

    private final CardProfileRepository profiles;

    public AmountRuleEvaluator(CardProfileRepository profiles) {
        this.profiles = profiles;
    }

    @Override
    public RuleType type() { return RuleType.AMOUNT; }

    @Override
    public Optional<Reason> check(FraudRule rule, EvaluationContext ctx) {
        long multiplier = RuleParams.longParam(rule, "multiplier");
        long minAmount = RuleParams.longParam(rule, "minAmountCents");
        if (ctx.amountCents() < minAmount) {
            return Optional.empty();                      // montant trop petit pour être suspect
        }
        return profiles.findById(ctx.panHash())           // pas de profil = pas d'historique = pas de règle
            .filter(p -> ctx.amountCents() > p.getAvgAmountCents() * multiplier)
            .map(p -> Reason.AMOUNT_UNUSUAL);
    }
}
