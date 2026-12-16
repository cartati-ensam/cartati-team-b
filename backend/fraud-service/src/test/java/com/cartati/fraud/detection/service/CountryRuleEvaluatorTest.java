package com.cartati.fraud.detection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.repository.CardProfileRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class CountryRuleEvaluatorTest {

    private static final String HASH = "a".repeat(64);
    private final CardProfileRepository profiles = mock(CardProfileRepository.class);
    private final CountryRuleEvaluator evaluator = new CountryRuleEvaluator(profiles);

    private FraudRule rule(List<String> allowed) {
        FraudRule r = BeanUtils.instantiateClass(FraudRule.class);
        r.setParams(Map.of("allowedCountries", allowed));
        return r;
    }

    private EvaluationContext ctx(String country) {
        return new EvaluationContext(HASH, 1000, country, Instant.parse("2027-01-15T10:00:00Z"));
    }

    private void profileHome(String country) {
        CardProfile p = BeanUtils.instantiateClass(CardProfile.class);
        ReflectionTestUtils.setField(p, "homeCountry", country);
        ReflectionTestUtils.setField(p, "avgAmountCents", 1000L);
        when(profiles.findById(HASH)).thenReturn(Optional.of(p));
    }

    @Test
    void neverFiresWithoutProfile() {
        assertThat(evaluator.check(rule(List.of()), ctx("FR"))).isEmpty();
    }

    @Test
    void doesNotFireInHomeCountry() {
        profileHome("MA");
        assertThat(evaluator.check(rule(List.of()), ctx("MA"))).isEmpty();
    }

    @Test
    void firesInOtherCountry() {
        profileHome("MA");
        assertThat(evaluator.check(rule(List.of()), ctx("FR"))).contains(Reason.COUNTRY_MISMATCH);
    }

    @Test
    void doesNotFireInAllowedCountry() {
        profileHome("MA");
        assertThat(evaluator.check(rule(List.of("FR")), ctx("FR"))).isEmpty();
    }
}
