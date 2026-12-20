package com.cartati.fraud.detection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.cartati.fraud.detection.domain.FraudRule;
import com.cartati.fraud.detection.domain.Reason;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;

class CumulativeRuleEvaluatorTest {

    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2027-01-15T10:00:00Z");

    private final FraudEventRepository events = mock(FraudEventRepository.class);
    private final CumulativeRuleEvaluator evaluator = new CumulativeRuleEvaluator(events);

    private FraudRule rule() {
        FraudRule r = BeanUtils.instantiateClass(FraudRule.class);
        r.setParams(Map.of("maxCumulativeCents", 500_000, "windowMinutes", 1440));
        return r;
    }

    private EvaluationContext ctx(long amount) { return new EvaluationContext(HASH, amount, "MA", NOW); }

    private void alreadySpent(long cents) {
        when(events.sumAllowedAmountSince(eq(HASH), any())).thenReturn(cents);
    }

    @Test
    void passesWhenTheTotalStaysBelowTheLimit() {
        alreadySpent(300_000);
        assertThat(evaluator.check(rule(), ctx(100_000))).isEmpty();
    }

    @Test
    void passesExactlyAtTheLimit() {
        alreadySpent(400_000);
        assertThat(evaluator.check(rule(), ctx(100_000))).isEmpty();           // 500000 = limite : accepté
    }

    @Test
    void firesOneCentAboveTheLimit() {
        alreadySpent(400_000);
        assertThat(evaluator.check(rule(), ctx(100_001))).contains(Reason.CUMULATIVE_AMOUNT_EXCEEDED);
    }

    @Test
    void anAmountAboveTheLimitAloneIsRefusedWithoutHistory() {
        alreadySpent(0);
        assertThat(evaluator.check(rule(), ctx(500_001))).contains(Reason.CUMULATIVE_AMOUNT_EXCEEDED);
    }

    @Test
    void theWindowIsTheConfiguredNumberOfMinutes() {
        alreadySpent(0);
        evaluator.check(rule(), ctx(1000));
        verify(events).sumAllowedAmountSince(HASH, Instant.parse("2027-01-14T10:00:00Z"));   // 24 h avant
    }
}
