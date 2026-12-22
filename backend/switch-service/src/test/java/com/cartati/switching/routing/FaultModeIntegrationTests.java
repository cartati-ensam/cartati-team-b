package com.cartati.switching.routing;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.cartati.switching.routing.dto.FaultType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.tracing.enabled=false",
        "cartati.issuer-resilience.minimum-number-of-calls=100"
})
@AutoConfigureMockMvc
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class FaultModeIntegrationTests {

    private static final UUID TEACHER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final WireMockServer fraudStub = new WireMockServer(wireMockConfig().dynamicPort());
    private static final WireMockServer issuerStub = new WireMockServer(wireMockConfig().dynamicPort());

    static {
        fraudStub.start();
        issuerStub.start();
    }

    @DynamicPropertySource
    static void downstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("cartati.downstream.fraud.base-url", fraudStub::baseUrl);
        // Fault modes are tested here, not the fraud timeout (SwitchAuthorizationFlowIntegrationTest does that):
        // a generous budget keeps the first, cold call to the WireMock fraud stub from becoming a refusal.
        registry.add("cartati.downstream.fraud.timeout-ms", () -> "2000");
    }

    @AfterAll
    static void stopStubs() {
        fraudStub.stop();
        issuerStub.stop();
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetState() {
        fraudStub.resetAll();
        issuerStub.resetAll();
        jdbc.update("DELETE FROM fault_rules");
        jdbc.update("DELETE FROM reversals");
        jdbc.update("DELETE FROM switch_messages");
        jdbc.update("DELETE FROM switch_transactions");
        jdbc.update("DELETE FROM bin_routes");
        jdbc.update("DELETE FROM issuers");
    }

    @Test
    void returnsAllFourFaultsDisabledInitially() throws Exception {
        mvc.perform(get("/api/admin/fault-mode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faults", hasSize(4)))
                .andExpect(jsonPath("$.faults[0].type").value("BANQUE_LENTE"))
                .andExpect(jsonPath("$.faults[1].type").value("BANQUE_INDISPONIBLE"))
                .andExpect(jsonPath("$.faults[2].type").value("REPONSE_PERDUE"))
                .andExpect(jsonPath("$.faults[3].type").value("MESSAGE_DUPLIQUE"))
                .andExpect(jsonPath("$.faults[0].enabled").value(false))
                .andExpect(jsonPath("$.faults[1].enabled").value(false))
                .andExpect(jsonPath("$.faults[2].enabled").value(false))
                .andExpect(jsonPath("$.faults[3].enabled").value(false));
    }

    @Test
    void exposesPaginatedJournalWithSafeFieldsAndFilters() throws Exception {
        UUID transactionId = UUID.randomUUID();
        insertIssuerAndRoute("497010", 2000);
        stubFraudAllow(transactionId);
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE",
                                 "authorizationCode":"AUTH-JOURNAL","respondedAt":"2026-12-19T10:00:01Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/admin/fault-mode/journal")
                        .param("transactionId", transactionId.toString())
                        .param("status", "AUTORISEE")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.content[0].maskedPan").value("497010******1234"))
                .andExpect(jsonPath("$.content[0].amountMinor").value(1250))
                .andExpect(jsonPath("$.content[0].currency").value("MAD"))
                .andExpect(jsonPath("$.content[0].status").value("AUTORISEE"))
                .andExpect(jsonPath("$.content[0].reversalSent").value(false))
                .andExpect(jsonPath("$.content[0].receivedAt").isNotEmpty())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void exposesAppliedFaultAndNeverReturnsTheFullPan() throws Exception {
        UUID transactionId = UUID.randomUUID();
        insertIssuerAndRoute("497010", 2000);
        enable(FaultType.BANQUE_INDISPONIBLE, "{\"enabled\":true}");
        stubFraudAllow(transactionId);

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"));

        String body = mvc.perform(get("/api/admin/fault-mode/journal")
                        .param("transactionId", transactionId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].fault").value("BANQUE_INDISPONIBLE"))
                .andExpect(jsonPath("$.content[0].status").value("REFUSEE"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(body).doesNotContain("4970101234561234").doesNotContain("\"cvv\"");
    }

    @Test
    void rejectsInvalidJournalPageSize() throws Exception {
        mvc.perform(get("/api/admin/fault-mode/journal")
                        .param("page", "0")
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FAULT_SETTING"));
    }

    @Test
    void enablesDisablesEveryFaultAndResetTurnsEverythingOff() throws Exception {
        for (FaultType type : FaultType.values()) {
            mvc.perform(put("/api/admin/fault-mode/{faultType}", type)
                            .header("X-User-Id", TEACHER_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(type == FaultType.BANQUE_LENTE
                                    ? "{\"enabled\":true,\"delayMs\":4000}"
                                    : "{\"enabled\":true}"))
                    .andExpect(status().isOk());
        }

        mvc.perform(get("/api/admin/fault-mode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faults[0].enabled").value(true))
                .andExpect(jsonPath("$.faults[1].enabled").value(true))
                .andExpect(jsonPath("$.faults[2].enabled").value(true))
                .andExpect(jsonPath("$.faults[3].enabled").value(true));

        for (FaultType type : FaultType.values()) {
            mvc.perform(put("/api/admin/fault-mode/{faultType}", type)
                            .header("X-User-Id", TEACHER_ID)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"enabled\":false}"))
                    .andExpect(status().isOk());
        }

        mvc.perform(delete("/api/admin/fault-mode")
                        .header("X-User-Id", TEACHER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faults[0].enabled").value(false))
                .andExpect(jsonPath("$.faults[1].enabled").value(false))
                .andExpect(jsonPath("$.faults[2].enabled").value(false))
                .andExpect(jsonPath("$.faults[3].enabled").value(false));
    }

    @Test
    void usesTheDefaultSlowDelayAndAuditsTheGatewayUser() throws Exception {
        mvc.perform(put("/api/admin/fault-mode/BANQUE_LENTE")
                        .header("X-User-Id", TEACHER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faults[0].enabled").value(true))
                .andExpect(jsonPath("$.faults[0].delayMs").value(4000));

        UUID activatedBy = jdbc.queryForObject(
                "SELECT activated_by FROM fault_rules WHERE mode = 'SLOW' "
                        + "ORDER BY created_at DESC LIMIT 1", UUID.class);
        assertThat(activatedBy).isEqualTo(TEACHER_ID);
    }

    @Test
    void acceptsZeroSlowDelayAndRejectsOtherInvalidSettings() throws Exception {
        mvc.perform(put("/api/admin/fault-mode/BANQUE_LENTE")
                        .header("X-User-Id", TEACHER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"delayMs\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faults[0].enabled").value(true))
                .andExpect(jsonPath("$.faults[0].delayMs").value(0));

        mvc.perform(put("/api/admin/fault-mode/BANQUE_LENTE")
                        .header("X-User-Id", TEACHER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"delayMs\":10001}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FAULT_SETTING"));

        mvc.perform(put("/api/admin/fault-mode/BANQUE_INDISPONIBLE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FAULT_SETTING"));

        mvc.perform(put("/api/admin/fault-mode/BANQUE_INDISPONIBLE")
                        .header("X-User-Id", TEACHER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"delayMs\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_FAULT_SETTING"));
    }

    @Test
    void banqueIndisponibleSkipsIssuerAndIsVisibleInLogs(CapturedOutput output) throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = insertIssuerAndRoute("497010", 2000);
        enable(FaultType.BANQUE_INDISPONIBLE, "{\"enabled\":true}");
        stubFraudAllow(transactionId);

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        issuerStub.verify(0, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
        assertThat(output.getOut())
                .contains("fault=BANQUE_INDISPONIBLE")
                .contains(transactionId.toString());
        assertThat(issuerId).isNotNull();
    }

    @Test
    void messageDupliqueSendsTheSameTransactionToIssuerTwice() throws Exception {
        UUID transactionId = UUID.randomUUID();
        insertIssuerAndRoute("497010", 2000);
        enable(FaultType.MESSAGE_DUPLIQUE, "{\"enabled\":true}");
        stubFraudAllow(transactionId);
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE",
                                 "authorizationCode":"AUTH-DUP","respondedAt":"2026-12-19T10:00:01Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        issuerStub.verify(2, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString())))
                .withRequestBody(matchingJsonPath("$.pan", equalTo("4970101234561234"))));
    }

    @Test
    void reponsePerdueDiscardsIssuerAnswerAndTriggersReversal() throws Exception {
        UUID transactionId = UUID.randomUUID();
        insertIssuerAndRoute("497010", 2000);
        enable(FaultType.REPONSE_PERDUE, "{\"enabled\":true}");
        stubFraudAllow(transactionId);
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE",
                                 "authorizationCode":"AUTH-LOST","respondedAt":"2026-12-19T10:00:01Z"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations/%s/reversal".formatted(transactionId)))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"ANNULEE",
                                 "respondedAt":"2026-12-19T10:00:02Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
        issuerStub.verify(1, postRequestedFor(urlEqualTo(
                        "/api/issuer/authorizations/%s/reversal".formatted(transactionId)))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
    }

    @Test
    void banqueLenteUsesTheThreeSecondBudgetAndTriggersReversal() throws Exception {
        UUID transactionId = UUID.randomUUID();
        insertIssuerAndRoute("497010", 3000);
        enable(FaultType.BANQUE_LENTE, "{\"enabled\":true,\"delayMs\":4000}");
        stubFraudAllow(transactionId);
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations/%s/reversal".formatted(transactionId)))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"ANNULEE",
                                 "respondedAt":"2026-12-19T10:00:04Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo(
                        "/api/issuer/authorizations/%s/reversal".formatted(transactionId)))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
    }

    private void enable(FaultType type, String body) throws Exception {
        mvc.perform(put("/api/admin/fault-mode/{faultType}", type)
                        .header("X-User-Id", TEACHER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private void stubFraudAllow(UUID transactionId) {
        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
    }

    private UUID insertIssuerAndRoute(String bin, int timeoutMs) {
        UUID issuerId = UUID.randomUUID();
        jdbc.update("INSERT INTO issuers (id, name, base_url, timeout_ms) VALUES (?, ?, ?, ?)",
                issuerId, "issuer-test", issuerStub.baseUrl(), timeoutMs);
        jdbc.update("INSERT INTO bin_routes (bin_prefix, issuer_id) VALUES (?, ?)", bin, issuerId);
        return issuerId;
    }

    private static String requestBody(UUID transactionId) {
        return """
                {
                  "transactionId": "%s",
                  "amountMinor": 1250,
                  "currency": "MAD",
                  "pan": "4970101234561234",
                  "expiry": "12/27",
                  "cvv": "123",
                  "channel": "TERMINAL",
                  "merchantId": "M-001",
                  "merchantCountry": "MA",
                  "requestedAt": "2026-12-19T10:00:00Z"
                }
                """.formatted(transactionId);
    }
}
