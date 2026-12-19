package com.cartati.switching.routing.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefundedTransactionQuery {

    private final JdbcTemplate jdbc;

    public RefundedTransactionQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Remboursements ABOUTIS (REMBOURSEE) du jour. Un remboursement en attente ou refusé n'est pas un mouvement d'argent. */
    @Transactional(readOnly = true)
    public List<RefundedTransaction> findRefunded(Instant fromInclusive, Instant toExclusive) {
        return jdbc.query("""
                select r.refund_id, r.transaction_id, r.amount_cents, r.issuer_id, t.pan_masked, t.acquirer_id
                from switch_refunds r
                join switch_transactions t on t.transaction_id = r.transaction_id
                where r.status = 'REMBOURSEE' and r.completed_at >= ? and r.completed_at < ?
                order by r.refund_id
                """,
            (rs, i) -> new RefundedTransaction(rs.getObject("refund_id", UUID.class),
                rs.getObject("transaction_id", UUID.class), rs.getLong("amount_cents"),
                rs.getString("pan_masked"), rs.getString("acquirer_id"), rs.getString("issuer_id")),
            Timestamp.from(fromInclusive), Timestamp.from(toExclusive));
    }
}
