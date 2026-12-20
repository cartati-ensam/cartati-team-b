package com.cartati.fraud.detection.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Contract test: every response of fraud-service must match
 * contracts/fraud-service.provides-to.switch-service.yaml
 * (cartati-platform). The contract is read from CONTRACTS_DIR (set by the CI), or from the
 * sibling folder ../cartati-platform/contracts when run locally. If the file is missing
 * the test FAILS (it never skips silently).
 */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class FraudContractTest {

    /** The contract fraud-service provides to switch-service (renamed from switch-fraud.yaml in contracts-sprint-2). */
    private static final String CONTRACT_FILE = "fraud-service.provides-to.switch-service.yaml";

    private static final OpenApiInteractionValidator VALIDATOR =
        OpenApiInteractionValidator.createForSpecificationUrl(specUrl()).build();

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;

    private static String specUrl() {
        String dir = System.getenv("CONTRACTS_DIR");
        Path base = (dir != null && !dir.isBlank())
            ? Path.of(dir)
            : Path.of("..", "..", "..", "cartati-platform", "contracts");
        Path spec = base.resolve(CONTRACT_FILE).toAbsolutePath().normalize();
        if (!Files.exists(spec)) {
            throw new IllegalStateException("Contract not found: " + spec + " (set CONTRACTS_DIR)");
        }
        return spec.toUri().toString();
    }

    private static String newHash() {
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    private static String body(UUID tx, String hash, long amount) {
        return """
            {"transactionId":"%s","panHash":"%s","amountMinor":%d,"currency":"MAD","country":"MA"}
            """.formatted(tx, hash, amount);
    }

    private ResultActions evaluate(UUID tx, String hash, long amount) throws Exception {
        return mvc.perform(post("/api/fraud/evaluate")
            .contentType(MediaType.APPLICATION_JSON).content(body(tx, hash, amount)));
    }

    @Test
    void evaluateAllowMatchesContract() throws Exception {
        evaluate(UUID.randomUUID(), newHash(), 1000)
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void evaluateDenyMatchesContract() throws Exception {
        String hash = newHash();
        for (int i = 0; i < 5; i++) evaluate(UUID.randomUUID(), hash, 1000);
        evaluate(UUID.randomUUID(), hash, 1000)
            .andExpect(jsonPath("$.decision").value("DENY"))
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void idempotencyConflictMatchesContract() throws Exception {
        UUID tx = UUID.randomUUID();
        String hash = newHash();
        evaluate(tx, hash, 1000);
        evaluate(tx, hash, 9999)
            .andExpect(status().isConflict())
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void listRulesMatchesContract() throws Exception {
        mvc.perform(get("/api/fraud/rules"))
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void updateRuleMatchesContract() throws Exception {
        String rule = """
            {"code":"FREQUENCY_DEFAULT","ruleType":"FREQUENCY","enabled":true,
             "params":{"maxCount":5,"windowMinutes":10}}""";
        mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(rule))
            .andExpect(status().isOk())
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void unknownRuleMatchesContract() throws Exception {
        mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON)
                .content("""
                            {"code":"NOPE","ruleType":"FREQUENCY","enabled":true}"""))
            .andExpect(status().isNotFound())
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void cumulativeDenyMatchesContract() throws Exception {
        String hash = newHash();
        evaluate(UUID.randomUUID(), hash, 200_000);
        evaluate(UUID.randomUUID(), hash, 200_000);
        evaluate(UUID.randomUUID(), hash, 200_000)
            .andExpect(jsonPath("$.reason").value("CUMULATIVE_AMOUNT_EXCEEDED"))
            .andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void riskScoreDenyMatchesContract() throws Exception {
        String country = """
                {"code":"COUNTRY_DEFAULT","ruleType":"COUNTRY","enabled":true,"params":{"allowedCountries":%s}}""";
        try {
            mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(country.formatted("[\"FR\"]")))
                .andExpect(status().isOk());
            String hash = newHash();
            for (int i = 0; i < 3; i++) evaluate(UUID.randomUUID(), hash, 1000);
            mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON).content("""
                            {"transactionId":"%s","panHash":"%s","amountMinor":5000,"currency":"MAD","country":"FR"}"""
                    .formatted(UUID.randomUUID(), hash)))
                .andExpect(jsonPath("$.reason").value("RISK_SCORE_HIGH"))
                .andExpect(openApi().isValid(VALIDATOR));
        } finally {
            mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(country.formatted("[]")));
        }
    }
}
