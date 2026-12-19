package com.cartati.switching.routing.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CapturedTransactionQuery {

    private final JdbcTemplate jdbc;

    public CapturedTransactionQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** ATTENTION : "captured_at" est une hypothèse. À aligner sur la façon dont le switch enregistre une capture. */
    @Transactional(readOnly = true)
    public List<CapturedTransaction> findCaptured(Instant fromInclusive, Instant toExclusive) {
        return jdbc.query("""
                select transaction_id, pan_masked, amount_cents, acquirer_id, issuer_id
                from switch_transactions
                where status = 'CAPTUREE' and captured_at >= ? and captured_at < ?
                order by transaction_id
                """,
            (rs, i) -> new CapturedTransaction(rs.getObject("transaction_id", UUID.class),
                rs.getString("pan_masked"), rs.getLong("amount_cents"),
                rs.getString("acquirer_id"), rs.getString("issuer_id")),
            Timestamp.from(fromInclusive), Timestamp.from(toExclusive));
    }
}
