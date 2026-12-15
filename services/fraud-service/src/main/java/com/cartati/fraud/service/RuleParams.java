package com.cartati.fraud.service;

import com.cartati.fraud.domain.FraudRule;
import java.util.List;

final class RuleParams {

    private RuleParams() {}

    static long longParam(FraudRule rule, String name) {
        Object v = rule.getParams().get(name);
        if (!(v instanceof Number n)) {
            throw new IllegalStateException("Rule " + rule.getCode() + ": missing numeric param " + name);
        }
        return n.longValue();
    }

    static List<String> stringList(FraudRule rule, String name) {
        Object v = rule.getParams().get(name);
        if (v instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
