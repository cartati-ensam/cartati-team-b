package com.cartati.fraud.detection.web;

import com.cartati.fraud.detection.dto.*;
import com.cartati.fraud.detection.service.FraudEvaluationService;
import com.cartati.fraud.detection.service.FraudRuleService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/fraud")
public class FraudController {

    private final FraudEvaluationService evaluation;
    private final FraudRuleService ruleService;

    public FraudController(FraudEvaluationService evaluation, FraudRuleService ruleService) {
        this.evaluation = evaluation;
        this.ruleService = ruleService;
    }

    @PostMapping("/evaluate")
    public FraudEvaluationResponse evaluate(@Valid @RequestBody FraudEvaluationRequest request) {
        return evaluation.evaluate(request);
    }

    @GetMapping("/rules")
    public List<FraudRuleDto> listRules() {
        return ruleService.list();
    }

    @PutMapping("/rules")
    public FraudRuleDto updateRule(@Valid @RequestBody FraudRuleDto rule) {
        return ruleService.update(rule);
    }
}
