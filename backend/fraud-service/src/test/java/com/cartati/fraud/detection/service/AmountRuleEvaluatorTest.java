package com.cartati.fraud.detection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class AmountRuleEvaluatorTest {

    private static final String HASH = "a".repeat(64);
    private final CardProfileRepository profiles = mock(CardProfileRepository.class);
    private final AmountRuleEvaluator evaluator = new AmountRuleEvaluator(profiles);

    private FraudRule rule() {
        FraudRule r = BeanUtils.instantiateClass(FraudRule.class);
        r.setParams(Map.of("multiplier", 5, "minAmountCents", 10000));
        return r;
    }

    private EvaluationContext ctx(long amount) {
        return new EvaluationContext(HASH, amount, "MA", Instant.parse("2027-01-15T10:00:00Z"));
    }

    private void profileWithAverage(long avg) {
        CardProfile p = BeanUtils.instantiateClass(CardProfile.class);
        ReflectionTestUtils.setField(p, "homeCountry", "MA");
        ReflectionTestUtils.setField(p, "avgAmountCents", avg);
        when(profiles.findById(HASH)).thenReturn(Optional.of(p));
    }

    @Test
    void neverFiresWithoutProfile() {
        assertThat(evaluator.check(rule(), ctx(999_999))).isEmpty();
    }

    @Test
    void firesWhenFarAboveAverage() {
        profileWithAverage(1000);
        assertThat(evaluator.check(rule(), ctx(20_000))).contains(Reason.AMOUNT_UNUSUAL);
    }

    @Test
    void doesNotFireBelowMinimumAmount() {
        profileWithAverage(1000);
        assertThat(evaluator.check(rule(), ctx(6_000))).isEmpty();      // > 5 x 1000 mais < 10000
    }

    @Test
    void doesNotFireExactlyAtThreshold() {
        profileWithAverage(2000);
        assertThat(evaluator.check(rule(), ctx(10_000))).isEmpty();     // = 5 x 2000, pas strictement supérieur
    }
}
