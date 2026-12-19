package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;

import com.cartati.switching.routing.service.CapturedTransaction;
import com.cartati.switching.routing.service.CapturedTransactionQuery;
import com.cartati.switching.routing.service.RefundedTransaction;
import com.cartati.switching.routing.service.RefundedTransactionQuery;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "cartati.clearing.outbox.enabled=false", "cartati.clearing.schedule.enabled=false"})
@Testcontainers
class ClearingMovementQueriesTest {

    private static final Instant FROM = Instant.parse("2026-03-10T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-03-11T00:00:00Z");
    private static final Instant NOON = Instant.parse("2026-03-10T12:00:00Z");

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired CapturedTransactionQuery captured;
    @Autowired RefundedTransactionQuery refunded;
    @Autowired JdbcTemplate jdbc;
    private UUID issuer;

    @BeforeEach
    void data() {
        for (String t : List.of("switch_refunds", "reversals", "switch_messages", "switch_transactions",
            "fault_rules", "bin_routes", "issuers")) {
            jdbc.update("delete from " + t);
        }
        issuer = UUID.randomUUID();
        jdbc.update("insert into issuers (id, name, base_url) values (?, 'ISS', 'http://issuer')", issuer);
    }

    private UUID tx(String status, Instant capturedAt, long amount) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into switch_transactions (transaction_id, idempotency_key, acquirer_id, issuer_id,
                    amount_cents, card_bin, pan_masked, status, captured_at)
                values (?, ?, 'ACQ01', ?, ?, '497010', '497010******1234', ?, ?)""",
            id, id.toString(), issuer, amount, status, capturedAt == null ? null : Timestamp.from(capturedAt));
        return id;
    }

    private UUID refund(UUID txId, String status, Instant completedAt, long amount) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into switch_refunds (refund_id, transaction_id, issuer_id, amount_cents, status, completed_at)
                values (?, ?, ?, ?, ?, ?)""",
            id, txId, issuer, amount, status, completedAt == null ? null : Timestamp.from(completedAt));
        return id;
    }

    @Test
    void returnsOnlyThePaymentsCapturedInTheUtcDay() {
        UUID inside = tx("CAPTUREE", Instant.parse("2026-03-10T15:30:00Z"), 12500);
        UUID atStart = tx("CAPTUREE", FROM, 200);                                  // borne basse incluse
        tx("CAPTUREE", TO, 300);                                                   // borne haute exclue
        tx("CAPTUREE", Instant.parse("2026-03-09T23:59:59Z"), 400);                // la veille
        tx("AUTORISEE", null, 500);                                                // autorisé, jamais capturé

        List<CapturedTransaction> found = captured.findCaptured(FROM, TO);

        assertThat(found).extracting(CapturedTransaction::transactionId).containsExactlyInAnyOrder(inside, atStart);
        CapturedTransaction c = found.stream().filter(x -> x.transactionId().equals(inside)).findFirst().orElseThrow();
        assertThat(c.amountCents()).isEqualTo(12500);
        assertThat(c.maskedPan()).isEqualTo("497010******1234");
        assertThat(c.acquirerId()).isEqualTo("ACQ01");
        assertThat(c.issuerId()).isEqualTo(issuer.toString());
    }

    @Test
    void aFullyRefundedPaymentIsStillACapture() {
        UUID id = tx("REMBOURSEE", NOON, 8000);
        assertThat(captured.findCaptured(FROM, TO)).extracting(CapturedTransaction::transactionId).containsExactly(id);
    }

    @Test
    void returnsOnlyCompletedRefundsOfTheDay() {
        UUID payment = tx("CAPTUREE", NOON.minus(Duration.ofDays(3)), 12500);
        UUID done = refund(payment, "REMBOURSEE", NOON, 3000);
        refund(payment, "SENT", NOON, 100);                                        // pas encore abouti
        refund(payment, "PENDING", null, 200);
        refund(payment, "REFUSEE", NOON, 300);
        refund(payment, "REMBOURSEE", TO, 400);                                    // lendemain (borne exclue)
        refund(payment, "REMBOURSEE", Instant.parse("2026-03-09T23:59:59Z"), 500); // la veille

        List<RefundedTransaction> found = refunded.findRefunded(FROM, TO);

        assertThat(found).hasSize(1);
        RefundedTransaction r = found.get(0);
        assertThat(r.refundId()).isEqualTo(done);
        assertThat(r.transactionId()).isEqualTo(payment);
        assertThat(r.amountCents()).isEqualTo(3000);
        assertThat(r.maskedPan()).isEqualTo("497010******1234");        // pris sur le paiement d'origine
        assertThat(r.acquirerId()).isEqualTo("ACQ01");
        assertThat(r.issuerId()).isEqualTo(issuer.toString());
    }

    @Test
    void twoPartialRefundsOfOnePaymentAreTwoMovements() {
        UUID payment = tx("CAPTUREE", NOON, 12500);
        UUID a = refund(payment, "REMBOURSEE", NOON, 1000);
        UUID b = refund(payment, "REMBOURSEE", NOON.plusSeconds(60), 2000);
        assertThat(refunded.findRefunded(FROM, TO)).extracting(RefundedTransaction::refundId).containsExactlyInAnyOrder(a, b);
    }

    @Test
    void theCaptureDateIsSetWhenAPaymentBecomesCaptured() {
        UUID id = tx("AUTORISEE", null, 1000);
        assertThat(jdbc.queryForObject("select captured_at from switch_transactions where transaction_id = ?", Timestamp.class, id)).isNull();
        jdbc.update("update switch_transactions set status = 'CAPTUREE' where transaction_id = ?", id);
        Timestamp at = jdbc.queryForObject("select captured_at from switch_transactions where transaction_id = ?", Timestamp.class, id);
        assertThat(at).isNotNull();
        assertThat(Duration.between(at.toInstant(), dbNow()).abs()).isLessThan(Duration.ofMinutes(1));
        // un paiement inséré directement capturé reçoit aussi sa date
        UUID direct = tx("CAPTUREE", null, 2000);
        assertThat(jdbc.queryForObject("select captured_at from switch_transactions where transaction_id = ?", Timestamp.class, direct)).isNotNull();
    }

    @Test
    void anExistingCaptureDateIsNeverOverwritten() {
        UUID id = tx("CAPTUREE", NOON, 1000);
        jdbc.update("update switch_transactions set status = 'REMBOURSEE' where transaction_id = ?", id);
        jdbc.update("update switch_transactions set amount_cents = 1000, status = 'REMBOURSEE' where transaction_id = ?", id);
        Timestamp at = jdbc.queryForObject("select captured_at from switch_transactions where transaction_id = ?", Timestamp.class, id);
        assertThat(at.toInstant()).isEqualTo(NOON);
    }

    @Test
    void theRefundDateIsSetWhenARefundIsCompleted() {
        UUID payment = tx("CAPTUREE", NOON, 5000);
        UUID r = refund(payment, "SENT", null, 1000);
        assertThat(jdbc.queryForObject("select completed_at from switch_refunds where refund_id = ?", Timestamp.class, r)).isNull();
        jdbc.update("update switch_refunds set status = 'REMBOURSEE' where refund_id = ?", r);
        Timestamp at = jdbc.queryForObject("select completed_at from switch_refunds where refund_id = ?", Timestamp.class, r);
        assertThat(at).isNotNull();
        assertThat(Duration.between(at.toInstant(), dbNow()).abs()).isLessThan(Duration.ofMinutes(1));
    }

    /** Heure de la base elle-même : les triggers utilisent now() de PostgreSQL, pas l'horloge de la JVM. */
    private Instant dbNow() {
        return jdbc.queryForObject("select now()", Timestamp.class).toInstant();
    }
}
