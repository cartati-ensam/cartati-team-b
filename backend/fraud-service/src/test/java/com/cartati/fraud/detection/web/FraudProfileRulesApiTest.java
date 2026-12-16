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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class FraudProfileRulesApiTest {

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
            .andExpect(jsonPath("$.decision").value("DENY"))
            .andExpect(jsonPath("$.reason").value(reason));
    }

    private ResultActions putRule(String json) throws Exception {
        return mvc.perform(put("/api/fraud/rules").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void amountFarAboveAverageIsDenied() throws Exception {
        String hash = newHash();
        for (int i = 0; i < 3; i++) allow(hash, 1000, "MA");
        deny(hash, 20_000, "MA", "AMOUNT_UNUSUAL");
    }

    @Test
    void amountBelowMinimumIsAllowedEvenIfAboveMultiplier() throws Exception {
        String hash = newHash();
        for (int i = 0; i < 2; i++) allow(hash, 1000, "MA");
        allow(hash, 6_000, "MA");
    }

    @Test
    void otherCountryIsDenied() throws Exception {
        String hash = newHash();
        allow(hash, 1000, "MA");
        deny(hash, 1000, "FR", "COUNTRY_MISMATCH");
    }

    @Test
    void firstPaymentSetsTheHomeCountry() throws Exception {
        String hash = newHash();
        allow(hash, 1000, "FR");
        allow(hash, 1000, "FR");
        deny(hash, 1000, "MA", "COUNTRY_MISMATCH");
    }

    @Test
    void extraCountryCanBeAllowedByConfiguration() throws Exception {
        String on = """
            {"code":"COUNTRY_DEFAULT","ruleType":"COUNTRY","enabled":true,"params":{"allowedCountries":["FR"]}}""";
        String off = """
            {"code":"COUNTRY_DEFAULT","ruleType":"COUNTRY","enabled":true,"params":{"allowedCountries":[]}}""";
        try {
            putRule(on).andExpect(status().isOk());
            String hash = newHash();
            allow(hash, 1000, "MA");
            allow(hash, 1000, "FR");
        } finally {
            putRule(off);
        }
    }

    @Test
    void invalidParamsAreRejected() throws Exception {
        putRule("""
            {"code":"AMOUNT_DEFAULT","ruleType":"AMOUNT","enabled":true,"params":{"multiplier":1,"minAmountCents":0}}""")
            .andExpect(status().isBadRequest());
        putRule("""
            {"code":"COUNTRY_DEFAULT","ruleType":"COUNTRY","enabled":true,"params":{"allowedCountries":["maroc"]}}""")
            .andExpect(status().isBadRequest());
    }
}
