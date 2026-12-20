package com.cartati.fraud.detection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cartati.fraud.detection.domain.CardProfile;
import com.cartati.fraud.detection.domain.FraudRule;
import com.cartati.fraud.detection.domain.Reason;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class ScoreRuleEvaluatorTest {

    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");

    private final FraudEventRepository events = mock(FraudEventRepository.class);
    private final CardProfileRepository profiles = mock(CardProfileRepository.class);
    private final ScoreRuleEvaluator evaluator = new ScoreRuleEvaluator(events, profiles);

    private FraudRule rule(int threshold) {
        FraudRule r = BeanUtils.instantiateClass(FraudRule.class);
        Map<String, Object> p = new HashMap<>();
        p.put("threshold", threshold);
        p.put("windowMinutes", 60);
        p.put("frequencyRef", 10);
        p.put("amountRef", 5);
        p.put("frequencyWeight", 25);
        p.put("amountWeight", 35);
        p.put("countryWeight", 30);
        p.put("newCardWeight", 10);
        r.setParams(p);
        return r;
    }

    private EvaluationContext ctx(long amount, String country) { return new EvaluationContext(HASH, amount, country, NOW); }

    private void knownCard(long avgCents) {
        CardProfile p = BeanUtils.instantiateClass(CardProfile.class);
        ReflectionTestUtils.setField(p, "homeCountry", "MA");
        ReflectionTestUtils.setField(p, "avgAmountCents", avgCents);
        when(profiles.findById(HASH)).thenReturn(Optional.of(p));
    }

    private void attempts(long n) {
        when(events.countByPanHashAndCreatedAtGreaterThanEqual(eq(HASH), any())).thenReturn(n);
    }

    @Test
    void anUnknownCardScoresOnlyTheNewCardWeight() {
        when(profiles.findById(HASH)).thenReturn(Optional.empty());
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isEqualTo(10);
    }

    @Test
    void aNormalPaymentOfAKnownCardScoresZero() {
        knownCard(1000);
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isZero();
    }

    @Test
    void aForeignCountryAddsItsWeight() {
        knownCard(1000);
        assertThat(evaluator.score(rule(60), ctx(1000, "FR"))).isEqualTo(30);
    }

    @Test
    void amountPointsGrowFromTheAverageToTheReferenceAndAreCapped() {
        knownCard(1000);
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isZero();        // égal à la moyenne
        assertThat(evaluator.score(rule(60), ctx(3000, "MA"))).isEqualTo(17);   // moitié du chemin : 35 x 2000 / 4000
        assertThat(evaluator.score(rule(60), ctx(5000, "MA"))).isEqualTo(35);   // 5 x la moyenne
        assertThat(evaluator.score(rule(60), ctx(20_000, "MA"))).isEqualTo(35); // plafonné
    }

    @Test
    void frequencyPointsGrowWithAttemptsAndAreCapped() {
        knownCard(1000);
        attempts(3);
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isEqualTo(7);    // 25 x 3 / 10
        attempts(10);
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isEqualTo(25);
        attempts(40);
        assertThat(evaluator.score(rule(60), ctx(1000, "MA"))).isEqualTo(25);   // plafonné à frequencyRef
    }

    @Test
    void signalsAddUp() {
        knownCard(1000);
        attempts(3);
        assertThat(evaluator.score(rule(60), ctx(5000, "FR"))).isEqualTo(72);   // 7 + 30 + 35
    }

    @Test
    void firesAtTheThresholdAndNotBelow() {
        knownCard(1000);
        attempts(0);
        assertThat(evaluator.check(rule(30), ctx(1000, "FR"))).contains(Reason.RISK_SCORE_HIGH);   // 30 >= 30
        assertThat(evaluator.check(rule(31), ctx(1000, "FR"))).isEmpty();                          // 30 < 31
    }

    @Test
    void aCombinationCanFireWhileEachSignalAloneDoesNot() {
        knownCard(1000);
        attempts(3);
        assertThat(evaluator.check(rule(60), ctx(1000, "FR"))).isEmpty();       // pays seul : 37
        assertThat(evaluator.check(rule(60), ctx(5000, "MA"))).isEmpty();       // montant seul : 42
        assertThat(evaluator.check(rule(60), ctx(5000, "FR"))).contains(Reason.RISK_SCORE_HIGH);   // ensemble : 72
    }

    @Test
    void aCardWithAZeroAverageNeverDividesByZero() {
        knownCard(0);
        assertThat(evaluator.score(rule(60), ctx(5000, "MA"))).isZero();
    }

    @Test
    void theWindowIsTheConfiguredNumberOfMinutes() {
        when(profiles.findById(HASH)).thenReturn(Optional.empty());
        evaluator.score(rule(60), ctx(1000, "MA"));
        verify(events).countByPanHashAndCreatedAtGreaterThanEqual(HASH, Instant.parse("2027-01-15T09:00:00Z"));
    }
}
