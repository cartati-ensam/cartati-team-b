package com.cartati.switching.routing;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.SwitchMessageEntity;
import com.cartati.switching.routing.service.TransactionJournalService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.tracing.enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class CaptureIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TransactionJournalService journal;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanFixtures() {
        jdbcTemplate.update("DELETE FROM switch_messages");
        jdbcTemplate.update("DELETE FROM reversals");
        jdbcTemplate.update("DELETE FROM switch_refunds");
        jdbcTemplate.update("DELETE FROM switch_transactions");
        jdbcTemplate.update("DELETE FROM bin_routes");
        jdbcTemplate.update("DELETE FROM issuers");
    }

    @Test
    void capturesAuthorizedPaymentAndIsIdempotent(CapturedOutput output) throws Exception {
        UUID transactionId = authorizedTransaction();
        String rawPan = "4970101234561234";

        var first = mvc.perform(post("/api/switch/authorizations/{transactionId}/capture", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.authorizationCode").value("AUTH-CAPTURE"))
                .andExpect(jsonPath("$.maskedPan").value("497010******1234"))
                .andReturn();

        var second = mvc.perform(post("/api/switch/authorizations/{transactionId}/capture", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andReturn();

        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode secondBody = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(secondBody).isEqualTo(firstBody);
        assertThat(journal.findTransaction(transactionId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(journal.findMessages(transactionId))
                .extracting(SwitchMessageEntity::getMessageType)
                .containsExactly("capture.request", "capture.response",
                        "capture.request", "capture.response");
        assertThat(journal.findCapturedTransactions(LocalDate.now(ZoneOffset.UTC)))
                .extracting(TransactionJournalService.CapturedTransaction::transactionId)
                .contains(transactionId);
        assertThat(output.getOut()).doesNotContain(rawPan);
    }

    @ParameterizedTest
    @EnumSource(value = TransactionStatus.class, names = {
            "EN_ATTENTE", "OTP_REQUIRED", "REFUSEE", "ANNULEE", "REMBOURSEE"
    })
    void rejectsCaptureFromAnyNonAuthorizedStatus(TransactionStatus status) throws Exception {
        UUID transactionId = transactionWithStatus(status);

        mvc.perform(post("/api/switch/authorizations/{transactionId}/capture", transactionId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
    }

    @Test
    void returnsNotFoundForUnknownTransaction() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mvc.perform(post("/api/switch/authorizations/{transactionId}/capture", transactionId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
    }

    private UUID authorizedTransaction() {
        UUID issuerId = insertIssuer();
        UUID transactionId = UUID.randomUUID();
        journal.openTransaction(transactionId, "idem-" + transactionId, "acquirer-service",
                issuerId, 6400, "497010", "497010******1234");
        journal.completeTransaction(transactionId, TransactionStatus.AUTORISEE, null,
                "ALLOW", "AUTH-CAPTURE", Instant.parse("2026-12-19T10:00:00Z"));
        return transactionId;
    }

    private UUID transactionWithStatus(TransactionStatus status) {
        UUID issuerId = insertIssuer();
        UUID transactionId = UUID.randomUUID();
        journal.openTransaction(transactionId, "idem-" + transactionId, "acquirer-service",
                issuerId, 6400, "497010", "497010******1234");
        if (status != TransactionStatus.EN_ATTENTE) {
            journal.completeTransaction(transactionId, status,
                    status == TransactionStatus.REFUSEE ? RefusalCode.CARTE_BLOQUEE : null,
                    null, null, Instant.parse("2026-12-19T10:00:00Z"));
        }
        return transactionId;
    }

    private UUID insertIssuer() {
        UUID issuerId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO issuers (id, name, base_url, timeout_ms) VALUES (?, ?, ?, ?)",
                issuerId, "issuer-capture-test", "http://issuer.test", 2000);
        return issuerId;
    }
}
