package com.cartati.switching.routing;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.tracing.enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
class SwitchAuthorizationFlowIntegrationTest {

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
        registry.add("cartati.downstream.fraud.timeout-ms", () -> "300");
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
        jdbc.update("DELETE FROM reversals");
        jdbc.update("DELETE FROM switch_messages");
        jdbc.update("DELETE FROM switch_transactions");
        jdbc.update("DELETE FROM bin_routes");
        jdbc.update("DELETE FROM issuers");
    }

    @Test
    void routesAuthorizationThroughFraudAndIssuerAndJournalsTheMessages() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-1",
                                 "maskedPan":"497010******1234","respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Transaction-Id", transactionId)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("AUTH-1"));

        fraudStub.verify(postRequestedFor(urlEqualTo("/api/fraud/evaluate"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString()))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString())))
                .withRequestBody(matchingJsonPath("$.panHash", matching("^[0-9a-f]{64}$"))));
        issuerStub.verify(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString()))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString())))
                .withRequestBody(matchingJsonPath("$.pan", equalTo("4970101234561234"))));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM switch_messages WHERE transaction_id = ?", Integer.class, transactionId))
                .isEqualTo(5);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("AUTORISEE");
        assertThat(jdbc.queryForObject(
                "SELECT issuer_id FROM switch_transactions WHERE transaction_id = ?", UUID.class, transactionId))
                .isEqualTo(issuerId);
        String journal = jdbc.queryForObject(
                "SELECT string_agg(payload_masked::text, ' ') FROM switch_messages WHERE transaction_id = ?",
                String.class, transactionId);
        assertThat(journal).doesNotContain("4970101234561234", "\"cvv\":\"123\"", "panHash");
    }

    @Test
    void routesPrepaidAndVirtualAuthorizationsToTheSameIssuer() throws Exception {
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");
        insertRoute("497011", issuerId);
        insertRoute("497012", issuerId);

        UUID prepaidTransactionId = UUID.randomUUID();
        UUID virtualTransactionId = UUID.randomUUID();
        String prepaidPan = "4970111234561234";
        String virtualPan = "4970121234561233";

        stubAllowedFraud(prepaidTransactionId);
        stubAllowedFraud(virtualTransactionId);
        stubIssuerAuthorization(prepaidTransactionId, "497011******1234");
        stubIssuerAuthorization(virtualTransactionId, "497012******1233");

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBodyForPan(prepaidTransactionId, prepaidPan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(prepaidTransactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBodyForPan(virtualTransactionId, virtualPan)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(virtualTransactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        issuerStub.verify(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.pan", equalTo(prepaidPan))));
        issuerStub.verify(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.pan", equalTo(virtualPan))));

        assertThat(jdbc.queryForObject(
                "SELECT issuer_id FROM switch_transactions WHERE transaction_id = ?",
                UUID.class, prepaidTransactionId)).isEqualTo(issuerId);
        assertThat(jdbc.queryForObject(
                "SELECT issuer_id FROM switch_transactions WHERE transaction_id = ?",
                UUID.class, virtualTransactionId)).isEqualTo(issuerId);

        String journal = jdbc.queryForObject(
                "SELECT string_agg(payload_masked::text, ' ') FROM switch_messages "
                        + "WHERE transaction_id IN (?, ?)",
                String.class, prepaidTransactionId, virtualTransactionId);
        assertThat(journal)
                .doesNotContain(prepaidPan, virtualPan)
                .contains("497011******1234", "497012******1233");
    }

    @Test
    void exposesStatusAndReversesAnAuthorizedTransactionIdempotently() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-STATUS",
                                 "respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        mvc.perform(get("/api/switch/authorizations/{transactionId}", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("AUTH-STATUS"));

        String reversalPath = "/api/issuer/authorizations/" + transactionId + "/reversal";
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo(reversalPath))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"ANNULEE",
                                 "respondedAt":"2026-12-17T10:00:02Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations/{transactionId}/reversal", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("ANNULEE"))
                .andExpect(jsonPath("$.maskedPan").value("497010******1234"));

        mvc.perform(post("/api/switch/authorizations/{transactionId}/reversal", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ANNULEE"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo(reversalPath))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("ANNULEE");
        String journal = jdbc.queryForObject(
                "SELECT string_agg(payload_masked::text, ' ') FROM switch_messages WHERE transaction_id = ?",
                String.class, transactionId);
        assertThat(journal).doesNotContain("4970101234561234", "\"cvv\":\"123\"");
    }

    @Test
    void returnsNotFoundForUnknownStatusAndReversal() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mvc.perform(get("/api/switch/authorizations/{transactionId}", transactionId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mvc.perform(post("/api/switch/authorizations/{transactionId}/reversal", transactionId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void refusesReversalAfterCaptureWithoutCallingIssuer() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-CAPTURE",
                                 "respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk());
        mvc.perform(post("/api/switch/authorizations/{transactionId}/capture", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"));

        mvc.perform(post("/api/switch/authorizations/{transactionId}/reversal", transactionId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        issuerStub.verify(0, postRequestedFor(urlEqualTo(
                "/api/issuer/authorizations/" + transactionId + "/reversal")));
    }

    @Test
    void duplicateAuthorizationReturnsTheStoredResponseWithoutCallingDownstreamAgain() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-IDEMP-1",
                                 "maskedPan":"497010******1234","respondedAt":"2026-12-19T02:00:01Z"}
                                """.formatted(transactionId))));

        String first = mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String duplicate = mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(duplicate).isEqualTo(first);
        fraudStub.verify(1, postRequestedFor(urlEqualTo("/api/fraud/evaluate")));
        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM switch_messages WHERE transaction_id = ?", Integer.class, transactionId))
                .isEqualTo(7);
        assertThat(jdbc.queryForObject(
                "SELECT authorization_code FROM switch_transactions WHERE transaction_id = ?",
                String.class, transactionId)).isEqualTo("AUTH-IDEMP-1");
    }

    @Test
    void duplicateWithDifferentBusinessDataReturnsConflictWithoutCallingIssuerAgain() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-CONFLICT",
                                 "maskedPan":"497010******1234","respondedAt":"2026-12-19T02:00:02Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk());

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId).replace("\"amountMinor\": 1250", "\"amountMinor\": 1300")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));

        fraudStub.verify(1, postRequestedFor(urlEqualTo("/api/fraud/evaluate")));
        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }

    @Test
    void concurrentDuplicateWaitsForTheFirstResultAndCallsIssuerOnce() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(700)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-CONCURRENT",
                                 "maskedPan":"497010******1234","respondedAt":"2026-12-19T02:00:03Z"}
                                """.formatted(transactionId))));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = executor.submit(() -> performAfter(start, transactionId));
            Future<String> second = executor.submit(() -> performAfter(start, transactionId));
            start.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        fraudStub.verify(1, postRequestedFor(urlEqualTo("/api/fraud/evaluate")));
        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations")));
    }

    private String performAfter(CountDownLatch start, UUID transactionId) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        return mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void relaysOtpChallengeAndResubmissionWithSameTransactionId() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));

        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", com.github.tomakehurst.wiremock.client.WireMock.absent()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"OTP_REQUIRED",
                                 "respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));

        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", equalTo("482915")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"OTP-1",
                                 "maskedPan":"497010******1234","respondedAt":"2026-12-17T10:00:02Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("OTP_REQUIRED"));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId, "482915")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("OTP-1"));

        issuerStub.verify(2, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString()))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString()))));
        issuerStub.verify(postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", equalTo("482915"))));
        fraudStub.verify(1, postRequestedFor(urlEqualTo("/api/fraud/evaluate"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));

        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("AUTORISEE");
        String journal = jdbc.queryForObject(
                "SELECT string_agg(payload_masked::text, ' ') FROM switch_messages WHERE transaction_id = ?",
                String.class, transactionId);
        assertThat(journal).contains("\"otp\": \"***\"")
                .doesNotContain("\"otp\": \"482915\"");
    }

    @Test
    void relaysOtpRetriesAndFinalInvalidOtpWithoutChangingTheIssuerDecision() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010");

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));

        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", com.github.tomakehurst.wiremock.client.WireMock.absent()))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"OTP_REQUIRED",
                                 "respondedAt":"2026-12-17T10:01:01Z"}
                                """.formatted(transactionId))));

        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", equalTo("000000")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"OTP_REQUIRED",
                                 "respondedAt":"2026-12-17T10:01:02Z"}
                                """.formatted(transactionId))));

        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.otp", equalTo("111111")))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"REFUSEE","refusalCode":"OTP_INVALIDE",
                                 "respondedAt":"2026-12-17T10:01:03Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("OTP_REQUIRED"));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId, "000000")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("OTP_REQUIRED"));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId, "111111")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("OTP_INVALIDE"));

        issuerStub.verify(3, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString()))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString()))));
        fraudStub.verify(1, postRequestedFor(urlEqualTo("/api/fraud/evaluate"))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("REFUSEE");
        assertThat(jdbc.queryForObject(
                "SELECT refusal_code FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("OTP_INVALIDE");
    }

    @Test
    void returnsCarteInconnueForAnUnknownBin() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId).replace("497010", "497999")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("CARTE_INCONNUE"));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM switch_transactions WHERE transaction_id = ?", Integer.class, transactionId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT issuer_id IS NULL FROM switch_transactions WHERE transaction_id = ?",
                Boolean.class, transactionId))
                .isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("REFUSEE");
        assertThat(jdbc.queryForObject(
                "SELECT refusal_code FROM switch_transactions WHERE transaction_id = ?",
                String.class, transactionId))
                .isEqualTo("CARTE_INCONNUE");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM switch_messages WHERE transaction_id = ?", Integer.class, transactionId))
                .isEqualTo(2);
        String journal = jdbc.queryForObject(
                "SELECT string_agg(payload_masked::text, ' ') FROM switch_messages WHERE transaction_id = ?",
                String.class, transactionId);
        assertThat(journal).doesNotContain("4979991234561234", "\"cvv\":\"123\"");
    }

    @Test
    void issuerTimeoutAtThreeSecondsReturnsBanqueIndisponibleWithoutRetryingAuthorization() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010", 3000);
        String reversalPath = "/api/issuer/authorizations/" + transactionId + "/reversal";

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(4000)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE",
                                 "authorizationCode":"TOO-LATE",
                                 "maskedPan":"497010******1234",
                                 "respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo(reversalPath))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"ANNULEE",
                                 "respondedAt":"2026-12-17T10:00:05Z"}
                                """.formatted(transactionId))));

        long started = System.nanoTime();
        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertThat(elapsedMs).isBetween(2500L, 3800L);
        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString()))));
        issuerStub.verify(1, postRequestedFor(urlEqualTo(reversalPath))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
        assertThat(jdbc.queryForObject(
                "SELECT status FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("REFUSEE");
        assertThat(jdbc.queryForObject(
                "SELECT refusal_code FROM switch_transactions WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("BANQUE_INDISPONIBLE");
    }

    @Test
    void issuerTimeoutSendsReversalWithSameTransactionIdAndRetriesOnlyTheReversal() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        insertIssuerAndRoute(issuerId, "497010", 3000);
        String reversalPath = "/api/issuer/authorizations/" + transactionId + "/reversal";

        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/fraud/evaluate"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(4000)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE",
                                 "authorizationCode":"TOO-LATE",
                                 "maskedPan":"497010******1234",
                                 "respondedAt":"2026-12-17T10:00:01Z"}
                                """.formatted(transactionId))));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo(reversalPath))
                .inScenario("reversal retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("retry"));
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo(reversalPath))
                .inScenario("reversal retry")
                .whenScenarioStateIs("retry")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"ANNULEE",
                                 "respondedAt":"2026-12-17T10:00:05Z"}
                                """.formatted(transactionId))));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestBody(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

        issuerStub.verify(1, postRequestedFor(urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString()))));
        issuerStub.verify(2, postRequestedFor(urlEqualTo(reversalPath))
                .withHeader("X-Transaction-Id", equalTo(transactionId.toString())));
        assertThat(jdbc.queryForObject(
                "SELECT status FROM reversals WHERE transaction_id = ?", String.class, transactionId))
                .isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject(
                "SELECT attempts FROM reversals WHERE transaction_id = ?", Integer.class, transactionId))
                .isEqualTo(2);
    }

    private void insertIssuerAndRoute(UUID issuerId, String bin) {
        insertIssuerAndRoute(issuerId, bin, 2000);
    }

    private void insertIssuerAndRoute(UUID issuerId, String bin, int timeoutMs) {
        jdbc.update("INSERT INTO issuers (id, name, base_url, timeout_ms) VALUES (?, ?, ?, ?)",
                issuerId, "issuer-test", issuerStub.baseUrl(), timeoutMs);
        jdbc.update("INSERT INTO bin_routes (bin_prefix, issuer_id) VALUES (?, ?)", bin, issuerId);
    }

    private void insertRoute(String bin, UUID issuerId) {
        jdbc.update("INSERT INTO bin_routes (bin_prefix, issuer_id) VALUES (?, ?)", bin, issuerId);
    }

    private void stubAllowedFraud(UUID transactionId) {
        fraudStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/fraud/evaluate"))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString())))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","decision":"ALLOW","reason":"NO_RULE_MATCH"}
                                """.formatted(transactionId))));
    }

    private void stubIssuerAuthorization(UUID transactionId, String maskedPan) {
        issuerStub.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(
                        urlEqualTo("/api/issuer/authorizations"))
                .withRequestBody(matchingJsonPath("$.transactionId", equalTo(transactionId.toString())))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"transactionId":"%s","status":"AUTORISEE","authorizationCode":"AUTH-%s",
                                 "maskedPan":"%s","respondedAt":"2026-12-21T10:00:01Z"}
                                """.formatted(transactionId, transactionId.toString().substring(0, 8), maskedPan))));
    }

    private static String requestBody(UUID transactionId) {
        return requestBody(transactionId, "4970101234561234", null);
    }

    private static String requestBody(UUID transactionId, String otp) {
        return requestBody(transactionId, "4970101234561234", otp);
    }

    private static String requestBodyForPan(UUID transactionId, String pan) {
        return requestBody(transactionId, pan, null);
    }

    private static String requestBody(UUID transactionId, String pan, String otp) {
        String otpField = otp == null ? "" : "\"otp\": \"%s\",\n                  ".formatted(otp);
        return """
                {
                  "transactionId": "%s",
                  "amountMinor": 1250,
                  "currency": "MAD",
                  "pan": "%s",
                  "expiry": "12/27",
                  "cvv": "123",
                  %s"channel": "TERMINAL",
                  "merchantId": "M-001",
                  "merchantCountry": "MA",
                  "requestedAt": "2026-12-17T10:00:00Z"
                }
                """.formatted(transactionId, pan, otpField);
    }
}
