package com.cartati.fraud.service;

import java.time.Instant;

public record EvaluationContext(String panHash, long amountCents, String country, Instant now) {}
