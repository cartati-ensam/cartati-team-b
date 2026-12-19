package com.cartati.fraud.token.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;


/** Sans TOKEN_ENCRYPTION_KEY : le module token répond 503, l'anti-fraude obligatoire continue de marcher. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "cartati.token.encryption-key="})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class TokenModuleDisabledTest {

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;

    @Test
    void tokenModuleAnswers503ButFraudDetectionStillWorks() throws Exception {
        mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"4970100000001234","issuerId":"ISS01","deviceId":"dev"}""".formatted(UUID.randomUUID())))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        mvc.perform(post("/api/fraud/evaluate").contentType(MediaType.APPLICATION_JSON).content("""
                {"transactionId":"%s","panHash":"%s","amountMinor":1000,"currency":"MAD","country":"MA"}"""
                .formatted(UUID.randomUUID(), "a".repeat(64))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.decision").value("ALLOW"));
    }
}
