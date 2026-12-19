package com.cartati.fraud.token.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;


/** Chaque réponse de create et revoke doit respecter fraud-service.provides-to.card-service.yaml. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class TokenCardContractTest {

    private static final OpenApiInteractionValidator VALIDATOR = OpenApiInteractionValidator
        .createForSpecificationUrl(ContractFiles.specUrl("fraud-service.provides-to.card-service.yaml")).build();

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
    void createMatchesContract() throws Exception {
        mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"4970100000001234","issuerId":"ISS01","deviceId":"device-abc-1"}"""
                .formatted(UUID.randomUUID())))
            .andExpect(status().isCreated()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void revokeMatchesContract() throws Exception {
        String body = mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"4970100000001234","issuerId":"ISS01","deviceId":"device-abc-1"}"""
            .formatted(UUID.randomUUID()))).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(body, "$.token");
        mvc.perform(post("/api/tokens/{t}/revoke", token))
            .andExpect(status().isNoContent()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void revokeUnknownTokenMatchesContract() throws Exception {
        mvc.perform(post("/api/tokens/{t}/revoke", "unknown-token"))
            .andExpect(status().isNotFound()).andExpect(openApi().isValid(VALIDATOR));
    }
}
