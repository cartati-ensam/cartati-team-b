package com.cartati.fraud.dto;

import com.cartati.fraud.domain.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record FraudRuleDto(
    @NotBlank String code,
    @NotNull RuleType ruleType,
    Map<String, Object> params,
    RuleAction action,
    @NotNull Boolean enabled) {}
