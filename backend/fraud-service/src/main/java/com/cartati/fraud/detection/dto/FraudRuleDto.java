package com.cartati.fraud.detection.dto;

import com.cartati.fraud.detection.domain.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;

public record FraudRuleDto(
    @NotBlank String code,
    @NotNull RuleType ruleType,
    Map<String, Object> params,
    RuleAction action,
    @NotNull Boolean enabled) {}
