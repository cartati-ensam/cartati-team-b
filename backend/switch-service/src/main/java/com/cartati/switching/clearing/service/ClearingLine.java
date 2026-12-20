package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.domain.ItemType;
import java.util.UUID;

/** Une ligne du fichier. CAPTURE : operationId = transactionId. REFUND : operationId = refund_id. */
public record ClearingLine(UUID transactionId, UUID operationId, ItemType type, String maskedPan,
                           long amountCents, String acquirerId, String issuerId) {}
