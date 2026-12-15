package com.cartati.fraud.service;

import com.cartati.fraud.domain.*;
import com.cartati.fraud.dto.FraudRuleDto;
import com.cartati.fraud.exception.InvalidRuleException;
import com.cartati.fraud.exception.RuleNotFoundException;
import com.cartati.fraud.repository.FraudRuleRepository;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        if (type == RuleType.FREQUENCY) {
            requirePositiveInt(params, "maxCount");
            requirePositiveInt(params, "windowMinutes");
        }
        // AMOUNT et COUNTRY : validation ajoutée avec CFL-97
    }

    private static void requirePositiveInt(Map<String, Object> params, String name) {
        if (!(params.get(name) instanceof Number n) || n.intValue() < 1) {
            throw new InvalidRuleException("param " + name + " must be an integer >= 1");
        }
    }

    private static FraudRuleDto toDto(FraudRule r) {
        return new FraudRuleDto(r.getCode(), r.getRuleType(), r.getParams(), r.getAction(), r.isEnabled());
    }
}
