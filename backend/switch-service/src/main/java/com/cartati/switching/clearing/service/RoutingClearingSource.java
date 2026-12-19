package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.routing.service.CapturedTransactionQuery;
import com.cartati.switching.routing.service.RefundedTransactionQuery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Le module clearing lit le journal du switch uniquement via routing.service (ADR-0004). */
@Component
class RoutingClearingSource implements ClearingSource {

    private final CapturedTransactionQuery captured;
    private final RefundedTransactionQuery refunded;

    RoutingClearingSource(CapturedTransactionQuery captured, RefundedTransactionQuery refunded) {
        this.captured = captured;
        this.refunded = refunded;
    }

    @Override
    public List<ClearingLine> linesBetween(Instant fromInclusive, Instant toExclusive) {
        List<ClearingLine> lines = new ArrayList<>();
        captured.findCaptured(fromInclusive, toExclusive).forEach(c -> lines.add(new ClearingLine(
            c.transactionId(), c.transactionId(), ItemType.CAPTURE,                   // CAPTURE : operationId = transactionId
            c.maskedPan(), c.amountCents(), c.acquirerId(), c.issuerId())));
        refunded.findRefunded(fromInclusive, toExclusive).forEach(r -> lines.add(new ClearingLine(
            r.transactionId(), r.refundId(), ItemType.REFUND,                         // REFUND : operationId = refundId
            r.maskedPan(), r.amountCents(), r.acquirerId(), r.issuerId())));
        return lines;
    }
}
