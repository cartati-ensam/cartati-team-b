package com.cartati.switching.routing.service;

import java.util.UUID;

public record CapturedTransaction(UUID transactionId, String maskedPan, long amountCents,
                                  String acquirerId, String issuerId) {}
