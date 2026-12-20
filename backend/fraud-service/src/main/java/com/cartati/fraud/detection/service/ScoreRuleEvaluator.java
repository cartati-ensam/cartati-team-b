package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.CardProfile;
import com.cartati.fraud.detection.domain.FraudRule;
import com.cartati.fraud.detection.domain.Reason;
import com.cartati.fraud.detection.domain.RuleType;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Score de risque combiné, 0 à 100. Chaque signal ajoute des points ; on refuse si score >= threshold.
 * Tout en entiers (jamais de double). Ne journalise ni PAN ni panHash.
 */
@Component
public class ScoreRuleEvaluator implements RuleEvaluator {

    private static final Logger log = LoggerFactory.getLogger(ScoreRuleEvaluator.class);

    private final FraudEventRepository events;
    private final CardProfileRepository profiles;

    public ScoreRuleEvaluator(FraudEventRepository events, CardProfileRepository profiles) {
        this.events = events;
        this.profiles = profiles;
    }

    @Override
    public RuleType type() { return RuleType.SCORE; }

    @Override
    public Optional<Reason> check(FraudRule rule, EvaluationContext ctx) {
        long threshold = RuleParams.longParam(rule, "threshold");
        int score = score(rule, ctx);
        log.info("risk score rule={} score={} threshold={}", rule.getCode(), score, threshold);
        return score >= threshold ? Optional.of(Reason.RISK_SCORE_HIGH) : Optional.empty();
    }

    /** Visible pour les tests. */
    int score(FraudRule rule, EvaluationContext ctx) {
        long frequencyWeight = RuleParams.longParam(rule, "frequencyWeight");
        long amountWeight = RuleParams.longParam(rule, "amountWeight");
        long countryWeight = RuleParams.longParam(rule, "countryWeight");
        long newCardWeight = RuleParams.longParam(rule, "newCardWeight");
        long frequencyRef = RuleParams.longParam(rule, "frequencyRef");
        long amountRef = RuleParams.longParam(rule, "amountRef");
        long windowMinutes = RuleParams.longParam(rule, "windowMinutes");

        long total = 0;

        // 1. fréquence : tentatives de la même carte dans la fenêtre, plafonnées à frequencyRef
        Instant since = ctx.now().minus(Duration.ofMinutes(windowMinutes));
        long attempts = events.countByPanHashAndCreatedAtGreaterThanEqual(ctx.panHash(), since);
        total += frequencyWeight * Math.min(attempts, frequencyRef) / frequencyRef;

        CardProfile profile = profiles.findById(ctx.panHash()).orElse(null);
        if (profile == null) {
            // 2. carte jamais vue : pas d'historique, donc ni signal de pays ni de montant
            total += newCardWeight;
        } else {
            // 3. pays différent du pays d'origine de la carte
            if (!profile.getHomeCountry().equals(ctx.country())) {
                total += countryWeight;
            }
            // 4. montant : 0 jusqu'à la moyenne, maximum quand il atteint amountRef x la moyenne
            long avg = profile.getAvgAmountCents();
            if (avg > 0 && ctx.amountCents() > avg) {
                long span = avg * (amountRef - 1);                    // amountRef >= 2 : span > 0
                long excess = Math.min(ctx.amountCents() - avg, span);
                total += amountWeight * excess / span;
            }
        }
        return (int) Math.min(total, 100);
    }
}
