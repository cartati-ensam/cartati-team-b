package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.messaging.EventPublisher;
import com.cartati.switching.clearing.service.ClearingLine;
import com.cartati.switching.clearing.service.ClearingOutbox;
import com.cartati.switching.clearing.service.ClearingSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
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
class ClearingEventPayloadTest {

    private static final String AUTH = "Bearer test-token";
    private static final AtomicInteger DAY = new AtomicInteger();

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", pg::getJdbcUrl);
        r.add("spring.datasource.username", pg::getUsername);
        r.add("spring.datasource.password", pg::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired ClearingOutbox outbox;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @MockBean ClearingSource source;
    @MockBean EventPublisher publisher;

    @BeforeEach
    void clean() {
        jdbc.update("delete from outbox_events where event_type = 'clearing.file.ready'");
        reset(publisher);
    }

    private static ClearingLine capture(long amount) {
        UUID id = UUID.randomUUID();
        return new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", amount, "ACQ01", "ISS01");
    }

    private record Published(LocalDate day, JsonNode event) {}

    private Published generateAndPublish() throws Exception {
        LocalDate day = LocalDate.of(2024, 1, 1).plusDays(DAY.incrementAndGet());
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(12500), capture(8000)));
        mvc.perform(post("/api/clearing/generate").param("date", day.toString()).header("Authorization", AUTH))
            .andExpect(status().isCreated());
        outbox.publishPending();
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(publisher).publish(eq("clearing.file.ready"), anyString(), body.capture());
        return new Published(day, mapper.readTree(body.getValue()));
    }

    @Test
    void theEventMatchesTheEventSchema() throws Exception {
        Published p = generateAndPublish();
        try (InputStream in = Files.newInputStream(ClearingContractFiles.path("events/clearing.file.ready.schema.json"))) {
            JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
            Set<ValidationMessage> errors = schema.validate(p.event());
            assertThat(errors).as(errors.toString()).isEmpty();
        }
    }

    @Test
    void theEventCarriesThePathTotalsAndTheSha256OfTheDownloadedFile() throws Exception {
        Published p = generateAndPublish();
        byte[] downloaded = mvc.perform(get("/api/clearing/files/{d}", p.day()).header("Authorization", AUTH))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(downloaded));

        assertThat(p.event().get("sha256").asText()).isEqualTo(sha);
        assertThat(p.event().get("downloadPath").asText()).isEqualTo("/api/clearing/files/" + p.day());
        assertThat(p.event().get("transactionCount").asInt()).isEqualTo(2);
        assertThat(p.event().get("totalAmountMinor").asLong()).isEqualTo(20500);
        assertThat(p.event().get("eventType").asText()).isEqualTo("clearing.file.ready");
    }

    @Test
    void theEventContainsNoCardData() throws Exception {
        Published p = generateAndPublish();
        assertThat(p.event().toString()).doesNotContain("maskedPan").doesNotContain("pan");
    }
}
