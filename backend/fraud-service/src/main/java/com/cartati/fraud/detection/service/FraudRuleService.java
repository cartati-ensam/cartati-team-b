package com.cartati.fraud.detection.service;

import com.cartati.fraud.detection.domain.*;
import com.cartati.fraud.detection.dto.FraudRuleDto;
import com.cartati.fraud.detection.exception.InvalidRuleException;
import com.cartati.fraud.detection.exception.RuleNotFoundException;
import com.cartati.fraud.detection.repository.FraudRuleRepository;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class FraudRuleService {

    private final FraudRuleRepository rules;

    public FraudRuleService(FraudRuleRepository rules) {
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public List<FraudRuleDto> list() {
        return rules.findAllByOrderByCodeAsc().stream().map(FraudRuleService::toDto).toList();
    }

    @Transactional
    public FraudRuleDto update(FraudRuleDto dto) {
        FraudRule rule = rules.findByCode(dto.code()).orElseThrow(() -> new RuleNotFoundException(dto.code()));
        if (dto.ruleType() != rule.getRuleType()) {
            throw new InvalidRuleException("ruleType of " + dto.code() + " cannot be changed");
        }
        if (dto.params() != null) {
            validateParams(rule.getRuleType(), dto.params());
            rule.setParams(dto.params());
        }
        if (dto.action() != null) rule.setAction(dto.action());
        rule.setEnabled(dto.enabled());
        return toDto(rules.save(rule));
    }

    private static void validateParams(RuleType type, Map<String, Object> params) {
        switch (type) {
            case FREQUENCY -> {
                requireInt(params, "maxCount", 1);
                requireInt(params, "windowMinutes", 1);
            }
            case AMOUNT -> {
                requireInt(params, "multiplier", 2);
                requireInt(params, "minAmountCents", 0);
            }
            case COUNTRY -> requireCountries(params);
            case CUMULATIVE -> {
                requireInt(params, "maxCumulativeCents", 1);
                requireInt(params, "windowMinutes", 1);
            }
            case SCORE -> validateScore(params);
        }
    }

    private static void validateScore(Map<String, Object> params) {
        requireInt(params, "threshold", 1);
        requireInt(params, "windowMinutes", 1);
        requireInt(params, "frequencyRef", 2);
        requireInt(params, "amountRef", 2);
        long sum = 0;
        for (String weight : List.of("frequencyWeight", "amountWeight", "countryWeight", "newCardWeight")) {
            requireInt(params, weight, 0);
            long value = ((Number) params.get(weight)).longValue();
            if (value > 100) {
                throw new InvalidRuleException("param " + weight + " must be <= 100");
            }
            sum += value;
        }
        if (sum > 100) {
            throw new InvalidRuleException("the weights must add up to at most 100");
        }
        if (((Number) params.get("threshold")).longValue() > sum) {
            throw new InvalidRuleException("threshold must not exceed the sum of the weights, the rule could never fire");
        }
    }

    private static void requireInt(Map<String, Object> params, String name, int min) {
        if (!(params.get(name) instanceof Number n) || n.longValue() < min) {
            throw new InvalidRuleException("param " + name + " must be an integer >= " + min);
        }
    }

    private static void requireCountries(Map<String, Object> params) {
        Object v = params.get("allowedCountries");
        if (v == null) return;
        if (!(v instanceof List<?> list)
            || !list.stream().allMatch(c -> c instanceof String s && s.matches("[A-Z]{2}"))) {
            throw new InvalidRuleException("param allowedCountries must be a list of ISO 3166-1 alpha-2 codes");
        }
    }

    private static FraudRuleDto toDto(FraudRule r) {
        return new FraudRuleDto(r.getCode(), r.getRuleType(), r.getParams(), r.getAction(), r.isEnabled());
    }
}
