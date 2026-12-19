package com.cartati.switching.routing.service;

import java.util.UUID;

public record RefundedTransaction(UUID refundId, UUID transactionId, long amountCents,
                                  String maskedPan, String acquirerId, String issuerId) {}
