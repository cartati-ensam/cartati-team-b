package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.dto.FraudEvaluationRequest;
import com.cartati.fraud.detection.dto.FraudEvaluationResponse;
import com.cartati.fraud.detection.exception.IdempotencyConflictException;
import com.cartati.fraud.detection.repository.FraudEventRepository;
import com.cartati.fraud.detection.repository.FraudRuleRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class FraudEvaluationService {

    private static final Logger log = LoggerFactory.getLogger(FraudEvaluationService.class);

    private final FraudRuleRepository rules;
    private final FraudEventRepository events;
    private final FraudEventWriter writer;
    private final Clock clock;
    private final Map<RuleType, RuleEvaluator> evaluators = new EnumMap<>(RuleType.class);

    public FraudEvaluationService(FraudRuleRepository rules, FraudEventRepository events,
                                  FraudEventWriter writer, Clock clock, List<RuleEvaluator> all) {
        this.rules = rules;
        this.events = events;
        this.writer = writer;
        this.clock = clock;
        all.forEach(e -> evaluators.put(e.type(), e));
    }

    /** Pas de @Transactional ici : l'écriture se fait dans FraudEventWriter. */
    public FraudEvaluationResponse evaluate(FraudEvaluationRequest req) {
        Optional<FraudEvent> existing = events.findByTransactionId(req.transactionId());
        if (existing.isPresent()) {
            return replay(existing.get(), req);
        }

        Instant now = Instant.now(clock);
        EvaluationContext ctx = new EvaluationContext(req.panHash(), req.amountMinor(), req.country(), now);
        Reason reason = firstFiredReason(ctx);
        Decision decision = (reason == null) ? Decision.ALLOW : Decision.DENY;
        if (reason == null) reason = Reason.NO_RULE_MATCH;

        FraudEvent event = new FraudEvent(req.transactionId(), req.panHash(), req.amountMinor(),
            req.country(), decision, reason, now);
        try {
            event = writer.save(event);
        } catch (DataIntegrityViolationException race) {
            // deux requêtes simultanées avec le même transactionId : la base a tranché
            FraudEvent winner = events.findByTransactionId(req.transactionId()).orElseThrow(() -> race);
            return replay(winner, req);
        }
        log.info("fraud evaluated txn={} decision={} reason={}", req.transactionId(), decision, reason);
        return toResponse(event);
    }

    private Reason firstFiredReason(EvaluationContext ctx) {
        for (FraudRule rule : rules.findByEnabledTrueOrderByCodeAsc()) {
            if (rule.getAction() != RuleAction.DENY) continue;
            RuleEvaluator evaluator = evaluators.get(rule.getRuleType());
            if (evaluator == null) continue;            // type pas encore implémenté (CFL-97)
            Optional<Reason> hit = evaluator.check(rule, ctx);
            if (hit.isPresent()) return hit.get();
        }
        return null;
    }

    private FraudEvaluationResponse replay(FraudEvent stored, FraudEvaluationRequest req) {
        boolean same = stored.getPanHash().equals(req.panHash())
            && stored.getAmountCents() == req.amountMinor()
            && stored.getCountry().equals(req.country());
        if (!same) {
            throw new IdempotencyConflictException(req.transactionId());
        }
        return toResponse(stored);
    }

    private static FraudEvaluationResponse toResponse(FraudEvent e) {
        return new FraudEvaluationResponse(e.getTransactionId(), e.getDecision(), e.getReason());
    }
}
