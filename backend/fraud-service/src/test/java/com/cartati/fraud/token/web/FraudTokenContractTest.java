package com.cartati.fraud.token.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.fraud.token.service.CryptogramVerifier;
import com.jayway.jsonpath.JsonPath;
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

/** Chaque réponse de /api/tokens/resolve doit respecter fraud-service.provides-to.switch-service.yaml. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class FraudTokenContractTest {

    private static final String DEVICE = "device-abc-1";
    private static final OpenApiInteractionValidator VALIDATOR = OpenApiInteractionValidator
        .createForSpecificationUrl(ContractFiles.specUrl("fraud-service.provides-to.switch-service.yaml")).build();

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;

    /** La création n'est pas validée ici (elle appartient à l'autre contrat). */
    private String createToken() throws Exception {
        String body = mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"4970100000001234","issuerId":"ISS01","deviceId":"%s"}"""
            .formatted(UUID.randomUUID(), DEVICE))).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions resolve(String token, String nonce, String cryptogram) throws Exception {
        return mvc.perform(post("/api/tokens/resolve").contentType(MediaType.APPLICATION_JSON).content("""
                {"transactionId":"%s","token":"%s","nonce":"%s","cryptogram":"%s"}"""
            .formatted(UUID.randomUUID(), token, nonce, cryptogram)));
    }

    private ResultActions resolveOk(String token, String nonce) throws Exception {
        return resolve(token, nonce, CryptogramVerifier.expected(DEVICE, token, nonce));
    }

    @Test
    void resolveOkMatchesContract() throws Exception {
        resolveOk(createToken(), UUID.randomUUID().toString())
            .andExpect(status().isOk()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void unknownTokenMatchesContract() throws Exception {
        resolve("unknown-token", "n1", "0".repeat(64))
            .andExpect(status().isNotFound()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void replayMatchesContract() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        resolveOk(token, nonce);
        resolveOk(token, nonce).andExpect(status().isConflict()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void invalidCryptogramMatchesContract() throws Exception {
        resolve(createToken(), "n1", "0".repeat(64))
            .andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void revokedTokenMatchesContract() throws Exception {
        String token = createToken();
        mvc.perform(post("/api/tokens/{t}/revoke", token));
        resolveOk(token, UUID.randomUUID().toString())
            .andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(VALIDATOR));
    }
}
