package com.cartati.fraud.detection.domain;
public enum Reason {
    NO_RULE_MATCH, FREQUENCY_EXCEEDED, AMOUNT_UNUSUAL, COUNTRY_MISMATCH,
    CUMULATIVE_AMOUNT_EXCEEDED, RISK_SCORE_HIGH
}
