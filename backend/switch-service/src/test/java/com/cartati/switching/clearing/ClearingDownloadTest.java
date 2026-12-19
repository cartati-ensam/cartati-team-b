package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.service.ClearingLine;
import com.cartati.switching.clearing.service.ClearingSource;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "cartati.clearing.access-token=test-token", "cartati.clearing.outbox.enabled=false",
    "cartati.clearing.schedule.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class ClearingDownloadTest {

    private static final String AUTH = "Bearer test-token";
    private static final AtomicInteger DAY = new AtomicInteger(200);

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

    private static LocalDate nextDay() { return LocalDate.of(2026, 1, 1).plusDays(DAY.incrementAndGet() % 300); }

    private static ClearingLine capture(long amount) {
        UUID id = UUID.randomUUID();
        return new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", amount, "ACQ01", "ISS01");
    }

    private LocalDate generated() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(12500), capture(8000)));
        mvc.perform(post("/api/clearing/generate").param("date", d.toString()).header("Authorization", AUTH))
            .andExpect(status().isCreated());
        return d;
    }

    @Test
    void downloadReturnsTheFileWithSecureHeaders() throws Exception {
        LocalDate d = generated();
        mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", AUTH))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/json"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().exists("ETag"))
            .andExpect(header().exists("X-Content-SHA256"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"CLR-" + d.toString().replace("-", "") + ".json\""))
            .andExpect(jsonPath("$.fileId").value("CLR-" + d.toString().replace("-", "")))
            .andExpect(jsonPath("$.totals.count").value(2))
            .andExpect(jsonPath("$.totals.amountMinor").value(20500))
            .andExpect(jsonPath("$.transactions[0].maskedPan").value("4970********1234"));
    }

    @Test
    void theHashHeaderIsTheSha256OfTheBody() throws Exception {
        LocalDate d = generated();
        var res = mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", AUTH))
            .andExpect(status().isOk()).andReturn().getResponse();
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(res.getContentAsByteArray()));
        assertThat(res.getHeader("X-Content-SHA256")).isEqualTo(sha);
        assertThat(res.getHeader("ETag")).isEqualTo("\"" + sha + "\"");
    }

    @Test
    void twoDownloadsAreByteForByteIdentical() throws Exception {
        LocalDate d = generated();
        var a = mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", AUTH)).andReturn().getResponse();
        var b = mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", AUTH)).andReturn().getResponse();
        assertThat(b.getContentAsByteArray()).isEqualTo(a.getContentAsByteArray());
        assertThat(b.getHeader("ETag")).isEqualTo(a.getHeader("ETag"));
    }

    @Test
    void theFileNeverContainsAFullCardNumber() throws Exception {
        LocalDate d = generated();
        String body = mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", AUTH))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainPattern("[0-9]{13,19}");
    }

    @Test
    void anUnknownDateIs404AndABadDateIs400() throws Exception {
        mvc.perform(get("/api/clearing/files/2020-01-01").header("Authorization", AUTH))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLEARING_FILE_NOT_FOUND"));
        mvc.perform(get("/api/clearing/files/hier").header("Authorization", AUTH))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void withoutTokenTheFileIsRefusedAndNothingLeaks() throws Exception {
        LocalDate d = generated();
        String body = mvc.perform(get("/api/clearing/files/{d}", d))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("transactions");
    }

    @Test
    void aWrongTokenIsRefused() throws Exception {
        LocalDate d = generated();
        mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", "Bearer wrong"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", "Bearer "))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyTheBearerSchemeIsAccepted() throws Exception {
        LocalDate d = generated();
        mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", "test-token"))
            .andExpect(status().isUnauthorized());                                       // pas de schéma
        mvc.perform(get("/api/clearing/files/{d}", d).header("X-Service-Token", "test-token"))
            .andExpect(status().isUnauthorized());                                       // ancien en-tête
        mvc.perform(get("/api/clearing/files/{d}", d).header("Authorization", "bearer test-token"))
            .andExpect(status().isOk());                                                 // schéma insensible à la casse
    }

    @Test
    void generationIsProtectedToo() throws Exception {
        mvc.perform(post("/api/clearing/generate").param("date", "2026-01-02")).andExpect(status().isUnauthorized());
    }

    @Test
    void theTokenIsNotNeededOutsideTheClearingApi() throws Exception {
        // /actuator/health répond 200, ou 503 si RabbitMQ est absent : l'essentiel est que le filtre ne la bloque pas (401)
        mvc.perform(get("/actuator/health"))
            .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401));
    }
}
