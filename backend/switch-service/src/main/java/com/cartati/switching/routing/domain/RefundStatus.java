package com.cartati.switching.routing.domain;

/** State stored for a refund movement in the switch journal. */
public enum RefundStatus {
    PENDING,
    SENT,
    REMBOURSEE,
    REFUSEE,
    FAILED
}
