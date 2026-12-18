package com.cartati.fraud.detection.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class FraudApiTest {

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;

    private static String newHash() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");   // 64 hex
    }

    private static String body(UUID tx, String hash, long amount, String country) {
        return """
            {"transactionId":"%s","panHash":"%s","amountMinor":%d,"currency":"MAD","country":"%s"}
            """.formatted(tx, hash, amount, country);
    }

    private void evaluate(String json, int expectedStatus, String decision) throws Exception {
        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().is(expectedStatus))
            .andExpect(jsonPath("$.decision").value(decision));
    }

    @Test
    void firstPaymentIsAllowedWithNoRuleMatch() throws Exception {
        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), newHash(), 1000, "MA")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.decision").value("ALLOW"))
            .andExpect(jsonPath("$.reason").value("NO_RULE_MATCH"));
    }

    @Test
    void sixthAttemptInWindowIsDenied() throws Exception {
        String hash = newHash();
        for (int i = 0; i < 5; i++) evaluate(body(UUID.randomUUID(), hash, 1000, "MA"), 200, "ALLOW");
        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), hash, 1000, "MA")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.decision").value("DENY"))
            .andExpect(jsonPath("$.reason").value("FREQUENCY_EXCEEDED"));
    }

    @Test
    void sameTransactionTwiceGivesSameAnswerAndCountsOnce() throws Exception {
        String hash = newHash();
        UUID tx = UUID.randomUUID();
        for (int i = 0; i < 3; i++) evaluate(body(tx, hash, 1000, "MA"), 200, "ALLOW");    // 1 seul événement
        for (int i = 0; i < 4; i++) evaluate(body(UUID.randomUUID(), hash, 1000, "MA"), 200, "ALLOW");
        // 1 + 4 = 5 événements : le prochain est refusé
        evaluate(body(UUID.randomUUID(), hash, 1000, "MA"), 200, "DENY");
    }

    @Test
    void sameTransactionWithOtherDataIsConflict() throws Exception {
        String hash = newHash();
        UUID tx = UUID.randomUUID();
        evaluate(body(tx, hash, 1000, "MA"), 200, "ALLOW");
        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON)
                .content(body(tx, hash, 9999, "MA")))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT")
            ).andExpect(jsonPath("$.instance").doesNotExist());
    }

    @Test
    void invalidPanHashIsRejected() throws Exception {
        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "not-a-hash", 1000, "MA")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void ruleIsConfigurable() throws Exception {
        String rule = """
            {"code":"FREQUENCY_DEFAULT","ruleType":"FREQUENCY","enabled":true,
             "params":{"maxCount":%d,"windowMinutes":10}}""";
        try {
            mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(rule.formatted(1)))
                .andExpect(status().isOk());
            String hash = newHash();
            evaluate(body(UUID.randomUUID(), hash, 1000, "MA"), 200, "ALLOW");
            evaluate(body(UUID.randomUUID(), hash, 1000, "MA"), 200, "DENY");   // seuil abaissé à 1
        } finally {
            mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(rule.formatted(5)));
        }
    }

    @Test
    void invalidRuleParamsAreRejected() throws Exception {
        mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"FREQUENCY_DEFAULT","ruleType":"FREQUENCY","enabled":true,"params":{"maxCount":0,"windowMinutes":10}}"""))
            .andExpect(status().isBadRequest());
    }

    @Test
    void unknownRuleIs404() throws Exception {
        mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content("""
                {"code":"NOPE","ruleType":"FREQUENCY","enabled":true}"""))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.instance").doesNotExist());
    }
}
