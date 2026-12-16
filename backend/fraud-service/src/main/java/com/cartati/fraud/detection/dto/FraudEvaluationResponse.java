package com.cartati.fraud.detection.dto;

import com.cartati.fraud.detection.domain.Decision;
import com.cartati.fraud.detection.domain.Reason;
import java.util.UUID;

public record FraudEvaluationResponse(UUID transactionId, Decision decision, Reason reason) {}
