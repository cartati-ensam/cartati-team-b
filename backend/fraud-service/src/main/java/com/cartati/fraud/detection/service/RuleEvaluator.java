package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.*;
import java.util.Optional;

public interface RuleEvaluator {
    RuleType type();
    /** Retourne le motif si la règle se déclenche, sinon vide. */
    Optional<Reason> check(FraudRule rule, EvaluationContext ctx);
}
