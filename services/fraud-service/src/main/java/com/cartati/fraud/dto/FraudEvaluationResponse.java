package com.cartati.fraud.dto;

import com.cartati.fraud.domain.Decision;
import com.cartati.fraud.domain.Reason;
import java.util.UUID;

public record FraudEvaluationResponse(UUID transactionId, Decision decision, Reason reason) {}
