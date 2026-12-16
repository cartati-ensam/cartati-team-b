package com.cartati.fraud.detection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;


class FrequencyRuleEvaluatorTest {

    private final FraudEventRepository events = mock(FraudEventRepository.class);
    private final FrequencyRuleEvaluator evaluator = new FrequencyRuleEvaluator(events);
    private final EvaluationContext ctx = new EvaluationContext("a".repeat(64), 1000, "MA", Instant.parse("2027-01-15T10:00:00Z"));

    private FraudRule rule() {
        FraudRule r = BeanUtils.instantiateClass(FraudRule.class);
        r.setParams(Map.of("maxCount", 5, "windowMinutes", 10));
        return r;
    }

    @Test
    void allowsWhenBelowLimit() {
        when(events.countByPanHashAndCreatedAtGreaterThanEqual(eq(ctx.panHash()), any())).thenReturn(4L);
        assertThat(evaluator.check(rule(), ctx)).isEmpty();
    }

    @Test
    void firesWhenLimitReached() {
        when(events.countByPanHashAndCreatedAtGreaterThanEqual(eq(ctx.panHash()), any())).thenReturn(5L);
        assertThat(evaluator.check(rule(), ctx)).contains(Reason.FREQUENCY_EXCEEDED);
    }

    @Test
    void windowStartsTenMinutesBeforeNow() {
        when(events.countByPanHashAndCreatedAtGreaterThanEqual(any(), any())).thenReturn(0L);
        evaluator.check(rule(), ctx);
        verify(events).countByPanHashAndCreatedAtGreaterThanEqual(ctx.panHash(), Instant.parse("2027-01-15T09:50:00Z"));
    }
}
