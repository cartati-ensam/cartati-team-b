package com.cartati.switching.routing;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.domain.SwitchMessageEntity;
import com.cartati.switching.routing.service.TransactionJournalService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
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
class RefundIntegrationTests {

    private static final OpenApiInteractionValidator CONTRACT_VALIDATOR =
            OpenApiInteractionValidator.createForSpecificationUrl(specUrl()).build();

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final WireMockServer issuerStub = new WireMockServer(0);
    private static final WireMockServer secondIssuerStub = new WireMockServer(0);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TransactionJournalService journal;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void startIssuerStub() {
        issuerStub.start();
        secondIssuerStub.start();
    }

    @AfterAll
    static void stopIssuerStub() {
        issuerStub.stop();
        secondIssuerStub.stop();
    }

    @BeforeEach
    void cleanFixtures() {
        issuerStub.resetAll();
        secondIssuerStub.resetAll();
        jdbcTemplate.update("DELETE FROM switch_messages");
        jdbcTemplate.update("DELETE FROM reversals");
        jdbcTemplate.update("DELETE FROM switch_refunds");
        jdbcTemplate.update("DELETE FROM switch_transactions");
        jdbcTemplate.update("DELETE FROM bin_routes");
        jdbcTemplate.update("DELETE FROM issuers");
    }

    @Test
    void routesRefundToTheIssuerRecordedAtAuthorizationEvenIfBinRouteChanges() throws Exception {
        UUID issuerATransaction = capturedTransaction(10_000, "497010", issuerStub);
        UUID issuerBTransaction = capturedTransaction(10_000, "497011", secondIssuerStub);
        UUID issuerARefund = UUID.randomUUID();
        UUID issuerBRefund = UUID.randomUUID();

        UUID issuerA = issuerIdFor(issuerATransaction);
        UUID issuerB = issuerIdFor(issuerBTransaction);
        jdbcTemplate.update("UPDATE bin_routes SET issuer_id = ? WHERE bin_prefix = ?",
                issuerB, "497010");
        jdbcTemplate.update("UPDATE bin_routes SET issuer_id = ? WHERE bin_prefix = ?",
                issuerA, "497011");

        stubRefund(issuerStub, issuerARefund, issuerATransaction, 1_000, "REMBOURSEE", null);
        stubRefund(secondIssuerStub, issuerBRefund, issuerBTransaction, 1_000, "REMBOURSEE", null);

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(issuerARefund, issuerATransaction, 1_000, "MAD")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(issuerBRefund, issuerBTransaction, 1_000, "MAD")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds"))
                .withHeader("X-Transaction-Id", equalTo(issuerATransaction.toString()))
                .withRequestBody(matchingJsonPath("$.refundId", equalTo(issuerARefund.toString())))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(issuerATransaction.toString()))));
        secondIssuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds"))
                .withHeader("X-Transaction-Id", equalTo(issuerBTransaction.toString()))
                .withRequestBody(matchingJsonPath("$.refundId", equalTo(issuerBRefund.toString())))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(issuerBTransaction.toString()))));
    }

    @Test
    void routesAFullRefundAndReplaysTheSameResponseWithoutCallingIssuerTwice(CapturedOutput output)
            throws Exception {
        UUID transactionId = capturedTransaction(10_000);
        UUID refundId = UUID.randomUUID();
        stubRefund(refundId, transactionId, 10_000, "REMBOURSEE", null);
        String body = refundBody(refundId, transactionId, 10_000, "MAD");

        var first = mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.refundId").value(refundId.toString()))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"))
                .andReturn();

        var second = mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMBOURSEE"))
                .andReturn();

        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode secondBody = objectMapper.readTree(second.getResponse().getContentAsString());
        assertThat(secondBody).isEqualTo(firstBody);
        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds")));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM switch_refunds WHERE refund_id = ?", Integer.class, refundId))
                .isEqualTo(1);
        // The payment remains CAPTUREE in the switch journal; the refund movement is
        // recorded independently so clearing keeps the original capture line.
        assertThat(journal.findTransaction(transactionId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(output.getOut()).doesNotContain("4970101234561234");
    }

    @Test
    void acceptsPartialRefundsOnlyUntilTheCapturedAmount() throws Exception {
        UUID transactionId = capturedTransaction(10_000);
        UUID firstRefund = UUID.randomUUID();
        UUID excessiveRefund = UUID.randomUUID();
        stubRefund(firstRefund, transactionId, 6_000, "REMBOURSEE", null);

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(firstRefund, transactionId, 6_000, "MAD")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(excessiveRefund, transactionId, 5_000, "MAD")))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_PAYMENT"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));

        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds")));
    }

    @Test
    void refusesRefundWhenThePaymentIsNotCaptured() throws Exception {
        UUID issuerId = insertIssuerAndRoute();
        UUID transactionId = UUID.randomUUID();
        journal.openTransaction(transactionId, "idem-" + transactionId, "acquirer-service",
                issuerId, 10_000, "497010", "497010******1234");
        journal.completeTransaction(transactionId, TransactionStatus.AUTORISEE, null,
                "ALLOW", "AUTH-REFUND", Instant.parse("2026-12-19T10:00:00Z"));

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(UUID.randomUUID(), transactionId, 1_000, "MAD")))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        issuerStub.verify(0, postRequestedFor(urlEqualTo("/api/issuer/refunds")));
    }

    @Test
    void returnsNotFoundForUnknownTransaction() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(UUID.randomUUID(), transactionId, 1_000, "MAD")))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
    }

    @Test
    void returnsTemporaryBankUnavailableWithoutPersistingARefund() throws Exception {
        UUID transactionId = capturedTransaction(10_000);
        UUID refundId = UUID.randomUUID();
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/refunds"))
                .willReturn(aResponse().withStatus(503)));

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(refundId, transactionId, 1_000, "MAD")))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM switch_refunds WHERE refund_id = ?", Integer.class, refundId))
                .isZero();
    }

    @Test
    void rejectsSameRefundIdWithDifferentBusinessData() throws Exception {
        UUID transactionId = capturedTransaction(10_000);
        UUID refundId = UUID.randomUUID();
        stubRefund(refundId, transactionId, 1_000, "REMBOURSEE", null);
        String firstBody = refundBody(refundId, transactionId, 1_000, "MAD");

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(firstBody))
                .andExpect(status().isOk());

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(refundId, transactionId, 2_000, "MAD")))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(CONTRACT_VALIDATOR))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/refunds")));
    }

    @Test
    void journalsRefundWithoutSensitiveCardData() throws Exception {
        UUID transactionId = capturedTransaction(10_000);
        UUID refundId = UUID.randomUUID();
        stubRefund(refundId, transactionId, 1_000, "REMBOURSEE", null);

        mvc.perform(post("/api/switch/refunds")
                        .contentType("application/json")
                        .content(refundBody(refundId, transactionId, 1_000, "MAD")))
                .andExpect(status().isOk());

        assertThat(journal.findMessages(transactionId))
                .extracting(SwitchMessageEntity::getMessageType)
                .contains("refund.request", "refund.response");
        assertThat(journal.findMessages(transactionId))
                .allSatisfy(message -> assertThat(message.getPayloadMasked().toString())
                        .doesNotContain("4970101234561234")
                        .doesNotContain("737")
                        .doesNotContain("482915"));
    }

    private UUID capturedTransaction(long amountMinor) {
        return capturedTransaction(amountMinor, "497010", issuerStub);
    }

    private UUID capturedTransaction(long amountMinor, String bin, WireMockServer targetIssuer) {
        UUID issuerId = insertIssuerAndRoute(bin, targetIssuer);
        UUID transactionId = UUID.randomUUID();
        journal.openTransaction(transactionId, "idem-" + transactionId, "acquirer-service",
                issuerId, amountMinor, bin, bin + "******1234");
        journal.completeTransaction(transactionId, TransactionStatus.AUTORISEE, null,
                "ALLOW", "AUTH-REFUND", Instant.parse("2026-12-19T10:00:00Z"));
        journal.capture(transactionId);
        return transactionId;
    }

    private UUID insertIssuerAndRoute() {
        return insertIssuerAndRoute("497010", issuerStub);
    }

    private UUID insertIssuerAndRoute(String bin, WireMockServer targetIssuer) {
        UUID issuerId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO issuers (id, name, base_url, timeout_ms) VALUES (?, ?, ?, ?)",
                issuerId, "issuer-refund-test-" + bin, targetIssuer.baseUrl(), 3000);
        jdbcTemplate.update(
                "INSERT INTO bin_routes (bin_prefix, issuer_id, active) VALUES (?, ?, ?)",
                bin, issuerId, true);
        return issuerId;
    }

    private UUID issuerIdFor(UUID transactionId) {
        return jdbcTemplate.queryForObject(
                "SELECT issuer_id FROM switch_transactions WHERE transaction_id = ?",
                UUID.class, transactionId);
    }

    private void stubRefund(UUID refundId, UUID transactionId, long amountMinor,
                            String status, RefusalCode refusalCode) {
        stubRefund(issuerStub, refundId, transactionId, amountMinor, status, refusalCode);
    }

    private void stubRefund(WireMockServer targetIssuer, UUID refundId, UUID transactionId,
                            long amountMinor, String status, RefusalCode refusalCode) {
        String refusal = refusalCode == null ? "null" : "\"" + refusalCode.name() + "\"";
        targetIssuer.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/refunds"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"refundId":"%s","transactionId":"%s","status":"%s",
                                 "amountMinor":%d,"refusalCode":%s,"respondedAt":"2026-12-19T10:01:00Z"}
                                """.formatted(refundId, transactionId, status, amountMinor, refusal))));
    }

    private static String refundBody(UUID refundId, UUID transactionId, long amountMinor, String currency) {
        return """
                {
                  "refundId": "%s",
                  "transactionId": "%s",
                  "amountMinor": %d,
                  "currency": "%s",
                  "reason": "merchant request",
                  "requestedAt": "2026-12-19T10:00:00Z"
                }
                """.formatted(refundId, transactionId, amountMinor, currency);
    }

    private static String specUrl() {
        String dir = System.getenv("CONTRACTS_DIR");
        Path base = (dir != null && !dir.isBlank())
                ? Path.of(dir)
                : Path.of("..", "..", "..", "cartati-platform", "contracts");
        Path spec = base.resolve("switch-service.provides-to.acquirer-service.yaml")
                .toAbsolutePath().normalize();
        if (!Files.exists(spec)) {
            throw new IllegalStateException("Contract not found: " + spec + " (set CONTRACTS_DIR)");
        }
        return spec.toUri().toString();
    }
}
