package com.cartati.switching.clearing;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.service.ClearingLine;
import com.cartati.switching.clearing.service.ClearingSource;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;

/**
 * Les réponses du téléchargement doivent respecter switch-service.provides-to.issuer-service.yaml.
 * Le 401 n'est pas validé ici : sans en-tête, la requête elle-même violerait la sécurité déclarée dans le contrat.
 */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "cartati.clearing.access-token=test-token", "cartati.clearing.outbox.enabled=false",
    "cartati.clearing.schedule.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class ClearingFileContractTest {

    private static final String AUTH = "Bearer test-token";
    private static final OpenApiInteractionValidator VALIDATOR = OpenApiInteractionValidator
        .createForSpecificationUrl(ClearingContractFiles.path("switch-service.provides-to.issuer-service.yaml")
            .toUri().toString()).build();

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;
    @MockBean ClearingSource source;

    private static ClearingLine capture(long amount) {
        UUID id = UUID.randomUUID();
        return new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", amount, "ACQ01", "ISS01");
    }

    /** Même contrat, mais seule la RÉPONSE est contrôlée : la requête "hier" viole volontairement le contrat. */
    private static final OpenApiInteractionValidator RESPONSE_ONLY = OpenApiInteractionValidator
        .createForSpecificationUrl(ClearingContractFiles.path("switch-service.provides-to.issuer-service.yaml")
            .toUri().toString())
        .withLevelResolver(LevelResolver.create()
            .withLevel("validation.request", ValidationReport.Level.IGNORE).build())
        .build();

    @Test
    void downloadMatchesContract() throws Exception {
        LocalDate day = LocalDate.of(2025, 6, 1);
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(12500), capture(8000)));
        mvc.perform(post("/api/clearing/generate").param("date", day.toString()).header("Authorization", AUTH))
            .andExpect(status().isCreated());                     // pas validé ici : hors contrat tant que P7 ne le déclare pas
        mvc.perform(get("/api/clearing/files/{d}", day).header("Authorization", AUTH))
            .andExpect(status().isOk()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void unknownDayMatchesContract() throws Exception {
        mvc.perform(get("/api/clearing/files/2020-01-01").header("Authorization", AUTH))
            .andExpect(status().isNotFound()).andExpect(openApi().isValid(VALIDATOR));
    }

    @Test
    void badDateMatchesContract() throws Exception {
        mvc.perform(get("/api/clearing/files/hier").header("Authorization", AUTH))
            .andExpect(status().isBadRequest()).andExpect(openApi().isValid(RESPONSE_ONLY));
    }
}
