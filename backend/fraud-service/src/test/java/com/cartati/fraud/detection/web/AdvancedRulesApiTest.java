package com.cartati.fraud.detection.web;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class AdvancedRulesApiTest {

    private static final String SCORE_DEFAULTS = """
            {"threshold":%d,"windowMinutes":60,"frequencyRef":10,"amountRef":5,
             "frequencyWeight":25,"amountWeight":35,"countryWeight":30,"newCardWeight":10}""";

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
        return (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
    }

    private ResultActions eval(String hash, long amount, String country) throws Exception {
        String json = """
                {"transactionId":"%s","panHash":"%s","amountMinor":%d,"currency":"MAD","country":"%s"}
                """.formatted(UUID.randomUUID(), hash, amount, country);
        return mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private void allow(String hash, long amount, String country) throws Exception {
        eval(hash, amount, country).andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("ALLOW"));
    }

    private void deny(String hash, long amount, String country, String reason) throws Exception {
        eval(hash, amount, country).andExpect(status().isOk())
            .andExpect(jsonPath("$.decision").value("DENY")).andExpect(jsonPath("$.reason").value(reason));
    }

    private ResultActions putRule(String json) throws Exception {
        return mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private void allowFranceAsExtraCountry(boolean on) throws Exception {
        putRule("""
                {"code":"COUNTRY_DEFAULT","ruleType":"COUNTRY","enabled":true,"params":{"allowedCountries":%s}}"""
            .formatted(on ? "[\"FR\"]" : "[]")).andExpect(status().isOk());
    }

    @Test
    void cumulativeSpendingIsDeniedAndDeniedPaymentsDoNotCount() throws Exception {
        String h = newHash();
        allow(h, 200_000, "MA");
        allow(h, 200_000, "MA");
        deny(h, 200_000, "MA", "CUMULATIVE_AMOUNT_EXCEEDED");    // 400000 + 200000 > 500000
        allow(h, 100_000, "MA");                                  // le refus ne compte pas : 400000 + 100000 = limite
        deny(h, 1, "MA", "CUMULATIVE_AMOUNT_EXCEEDED");           // 500000 + 1
    }

    @Test
    void theCumulativeLimitIsConfigurable() throws Exception {
        try {
            putRule("""
                    {"code":"CUMULATIVE_DEFAULT","ruleType":"CUMULATIVE","enabled":true,
                     "params":{"maxCumulativeCents":3000,"windowMinutes":1440}}""").andExpect(status().isOk());
            String h = newHash();
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");                                       // 3000 = limite
            deny(h, 1000, "MA", "CUMULATIVE_AMOUNT_EXCEEDED");
        } finally {
            putRule("""
                    {"code":"CUMULATIVE_DEFAULT","ruleType":"CUMULATIVE","enabled":true,
                     "params":{"maxCumulativeCents":500000,"windowMinutes":1440}}""");
        }
    }

    @Test
    void aCombinedScoreDeniesWhenEverySimpleRulePasses() throws Exception {
        try {
            allowFranceAsExtraCountry(true);                  // la règle "pays" laisse passer FR
            String h = newHash();
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");
            // 5000 = 5 x la moyenne (pas "strictement supérieur", et sous le minimum de 100 MAD),
            // FR est autorisé, 3 tentatives < 5 : aucune règle simple ne se déclenche. Score : 7 + 30 + 35 = 72
            deny(h, 5000, "FR", "RISK_SCORE_HIGH");
            allow(h, 1000, "FR");                             // pays seul : 10 + 30 = 40 < 60
        } finally {
            allowFranceAsExtraCountry(false);
        }
    }

    @Test
    void theScoreThresholdIsConfigurable() throws Exception {
        try {
            allowFranceAsExtraCountry(true);
            putRule("{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true,\"params\":"
                + SCORE_DEFAULTS.formatted(20) + "}").andExpect(status().isOk());
            String h = newHash();
            allow(h, 1000, "MA");
            deny(h, 1000, "FR", "RISK_SCORE_HIGH");           // 2 + 30 = 32 >= 20 (avec le seuil par défaut de 60 : accepté)
        } finally {
            putRule("{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true,\"params\":"
                + SCORE_DEFAULTS.formatted(60) + "}");
            allowFranceAsExtraCountry(false);
        }
    }

    @Test
    void aDisabledScoreRuleDoesNothing() throws Exception {
        try {
            allowFranceAsExtraCountry(true);
            putRule("{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":false}").andExpect(status().isOk());
            String h = newHash();
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");
            allow(h, 1000, "MA");
            allow(h, 5000, "FR");                             // serait refusé avec le score actif
        } finally {
            putRule("{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true}");
            allowFranceAsExtraCountry(false);
        }
    }

    @Test
    void invalidAdvancedParametersAreRejected() throws Exception {
        for (String body : new String[] {
            // somme des poids > 100
            "{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true,\"params\":"
                + SCORE_DEFAULTS.formatted(60).replace("\"newCardWeight\":10", "\"newCardWeight\":50") + "}",
            // seuil supérieur à la somme des poids : la règle ne se déclencherait jamais
            "{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true,\"params\":"
                + SCORE_DEFAULTS.formatted(101) + "}",
            // frequencyRef trop petit
            "{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"SCORE\",\"enabled\":true,\"params\":"
                + SCORE_DEFAULTS.formatted(60).replace("\"frequencyRef\":10", "\"frequencyRef\":1") + "}",
            // plafond cumulé nul, fenêtre nulle
            "{\"code\":\"CUMULATIVE_DEFAULT\",\"ruleType\":\"CUMULATIVE\",\"enabled\":true,"
                + "\"params\":{\"maxCumulativeCents\":0,\"windowMinutes\":1440}}",
            "{\"code\":\"CUMULATIVE_DEFAULT\",\"ruleType\":\"CUMULATIVE\",\"enabled\":true,"
                + "\"params\":{\"maxCumulativeCents\":1000,\"windowMinutes\":0}}"}) {
            putRule(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void theRuleTypeOfAnAdvancedRuleCannotChange() throws Exception {
        putRule("{\"code\":\"SCORE_DEFAULT\",\"ruleType\":\"CUMULATIVE\",\"enabled\":true}")
            .andExpect(status().isBadRequest());
    }

    @Test
    void theAdvancedRulesAreSeededAndListed() throws Exception {
        mvc.perform(get("/api/fraud/rules")).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.code=='CUMULATIVE_DEFAULT')].ruleType").value(hasItem("CUMULATIVE")))
            .andExpect(jsonPath("$[?(@.code=='SCORE_DEFAULT')].ruleType").value(hasItem("SCORE")));
    }
}
