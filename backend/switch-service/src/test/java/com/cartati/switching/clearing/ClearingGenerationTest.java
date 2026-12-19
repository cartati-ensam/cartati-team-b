package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.dto.ClearingFile;
import com.cartati.switching.clearing.service.ClearingFileService;
import com.cartati.switching.clearing.service.ClearingLine;
import com.cartati.switching.clearing.service.ClearingSource;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "cartati.clearing.access-token=test-token", "cartati.clearing.outbox.enabled=false",
    "cartati.clearing.schedule.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class ClearingGenerationTest {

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
    @Autowired JdbcTemplate jdbc;
    @Autowired ClearingFileService files;
    @Autowired ObjectMapper mapper;
    @MockBean ClearingSource source;

    /** Un jour passé différent par test : les tests ne se gênent pas. */
    private static LocalDate nextDay() { return LocalDate.of(2026, 1, 1).plusDays(DAY.incrementAndGet()); }

    private static ClearingLine capture(long amount) {
        UUID id = UUID.randomUUID();
        return new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", amount, "ACQ01", "ISS01");
    }

    private static ClearingLine refundOf(ClearingLine capture, long amount) {
        return new ClearingLine(capture.transactionId(), UUID.randomUUID(), ItemType.REFUND,
            capture.maskedPan(), amount, capture.acquirerId(), capture.issuerId());
    }

    private ResultActions generate(LocalDate date) throws Exception {
        return mvc.perform(post("/api/clearing/generate").param("date", date.toString()).header("Authorization", AUTH));
    }

    private int count(String sql, Object... args) { return jdbc.queryForObject(sql, Integer.class, args); }

    private int batches(LocalDate d) { return count("select count(*) from clearing_batches where clearing_date = ?", java.sql.Date.valueOf(d)); }

    @Test
    void generateStoresTheGivenCapturesAndTheirNetTotal() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(12500), capture(8000), capture(4990)));
        generate(d).andExpect(status().isCreated())
            .andExpect(jsonPath("$.fileId").value("CLR-" + d.toString().replace("-", "")))
            .andExpect(jsonPath("$.businessDate").value(d.toString()))
            .andExpect(jsonPath("$.currency").value("MAD"))
            .andExpect(jsonPath("$.count").value(3))
            .andExpect(jsonPath("$.amountMinor").value(25490));
        assertThat(count("select count(*) from clearing_items i join clearing_batches b on b.id = i.batch_id where b.clearing_date = ?",
            java.sql.Date.valueOf(d))).isEqualTo(3);
    }

    @Test
    void generatingTwiceReturnsTheSameBatchWithoutAskingTheSourceAgain() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(1000), capture(2000)));
        String first = generate(d).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = generate(d).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);                       // même fileId, même generatedAt
        verify(source, times(1)).linesBetween(any(), any());
        assertThat(batches(d)).isEqualTo(1);
    }

    @Test
    void anEmptyDayGivesAnEmptyBatch() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of());
        generate(d).andExpect(status().isCreated()).andExpect(jsonPath("$.count").value(0)).andExpect(jsonPath("$.amountMinor").value(0));
    }

    @Test
    void theSourceIsAskedForExactlyThatUtcDay() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of());
        generate(d).andExpect(status().isCreated());
        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> to = ArgumentCaptor.forClass(Instant.class);
        verify(source).linesBetween(from.capture(), to.capture());
        assertThat(from.getValue()).isEqualTo(d.atStartOfDay(ZoneOffset.UTC).toInstant());
        assertThat(to.getValue()).isEqualTo(d.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    @Test
    void theFileIsSortedAndMatchesTheStoredTotals() throws Exception {
        LocalDate d = nextDay();
        List<ClearingLine> lines = new ArrayList<>(List.of(capture(300), capture(100), capture(200), capture(400)));
        when(source.linesBetween(any(), any())).thenReturn(lines);
        generate(d).andExpect(status().isCreated());

        ClearingFile file = files.findByDate(d).orElseThrow();
        List<String> ids = file.transactions().stream().map(l -> l.operationId().toString()).toList();
        assertThat(ids).isSorted();
        assertThat(file.totals().count()).isEqualTo(4);
        assertThat(file.totals().amountMinor()).isEqualTo(1000);
        assertThat(file.transactions()).allMatch(l -> l.type().equals("CAPTURE"));
        assertThat(file.generatedAt().getNano()).isZero();          // tronqué à la seconde
    }

    @Test
    void theFileMatchesTheJsonSchemaOfTheContract() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(15050), capture(8000)));
        generate(d).andExpect(status().isCreated());

        JsonNode json = mapper.readTree(mapper.writeValueAsBytes(files.findByDate(d).orElseThrow()));
        try (InputStream in = Files.newInputStream(ClearingContractFiles.path("clearing-file.schema.json"))) {
            JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
            Set<ValidationMessage> errors = schema.validate(json);
            assertThat(errors).as(errors.toString()).isEmpty();
        }
    }

    @Test
    void aFutureDateOrABadParameterIsRefused() throws Exception {
        generate(LocalDate.now(ZoneOffset.UTC).plusDays(1)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR")).andExpect(jsonPath("$.instance").doesNotExist());
        mvc.perform(post("/api/clearing/generate").param("date", "15/01/2026").header("Authorization", AUTH))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/api/clearing/generate").header("Authorization", AUTH))
            .andExpect(status().isBadRequest());
    }

    @Test
    void simultaneousGenerationsCreateExactlyOneBatch() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(capture(1000), capture(2000)));
        int n = 4;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                tasks.add(() -> { ready.countDown(); ready.await(); return generate(d).andReturn().getResponse().getStatus(); });
            }
            for (Future<Integer> f : pool.invokeAll(tasks)) statuses.add(f.get());
        } finally {
            pool.shutdownNow();
        }
        assertThat(statuses.stream().filter(s -> s == 201)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(n - 1);
        assertThat(batches(d)).isEqualTo(1);
    }

    @Test
    void aFullCardNumberIsRefusedAndNothingIsSaved() throws Exception {
        LocalDate d = nextDay();
        UUID id = UUID.randomUUID();
        when(source.linesBetween(any(), any())).thenReturn(List.of(
            new ClearingLine(id, id, ItemType.CAPTURE, "4970100000001234", 1000, "ACQ01", "ISS01")));
        String body = generate(d).andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("4970100000001234");
        assertThat(batches(d)).isZero();
    }

    @Test
    void anInconsistentSourceIsRefusedAndNothingIsSaved() throws Exception {
        LocalDate d = nextDay();
        UUID id = UUID.randomUUID();
        ClearingLine ok = capture(500);
        ClearingLine wrongOperation = new ClearingLine(id, UUID.randomUUID(), ItemType.CAPTURE, "4970********1234", 100, "ACQ01", "ISS01");
        ClearingLine zero = new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", 0, "ACQ01", "ISS01");

        when(source.linesBetween(any(), any())).thenReturn(List.of(ok, wrongOperation));
        generate(d).andExpect(status().isInternalServerError());
        when(source.linesBetween(any(), any())).thenReturn(List.of(ok, ok));            // doublon
        generate(d).andExpect(status().isInternalServerError());
        when(source.linesBetween(any(), any())).thenReturn(List.of(ok, zero));
        generate(d).andExpect(status().isInternalServerError());
        assertThat(batches(d)).isZero();
    }

    @Test
    void refundsAreSubtractedFromTheNetTotalAndMatchTheSchema() throws Exception {
        LocalDate d = nextDay();
        ClearingLine c1 = capture(12500);
        when(source.linesBetween(any(), any())).thenReturn(List.of(c1, capture(8000), refundOf(c1, 3000)));
        generate(d).andExpect(status().isCreated())
            .andExpect(jsonPath("$.count").value(3))
            .andExpect(jsonPath("$.amountMinor").value(17500));          // 12500 + 8000 - 3000

        ClearingFile file = files.findByDate(d).orElseThrow();
        ClearingFile.Line refund = file.transactions().stream().filter(l -> l.type().equals("REFUND")).findFirst().orElseThrow();
        assertThat(refund.operationId()).isNotEqualTo(refund.transactionId());
        assertThat(refund.transactionId()).isEqualTo(c1.transactionId());

        JsonNode json = mapper.readTree(mapper.writeValueAsBytes(file));
        try (InputStream in = Files.newInputStream(ClearingContractFiles.path("clearing-file.schema.json"))) {
            JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
            assertThat(schema.validate(json)).isEmpty();
        }
    }

    @Test
    void twoPartialRefundsOfTheSamePaymentAreBothKept() throws Exception {
        LocalDate d = nextDay();
        ClearingLine c1 = capture(12500);
        when(source.linesBetween(any(), any())).thenReturn(List.of(c1, refundOf(c1, 1000), refundOf(c1, 2000)));
        generate(d).andExpect(status().isCreated())
            .andExpect(jsonPath("$.count").value(3))
            .andExpect(jsonPath("$.amountMinor").value(9500));
    }

    @Test
    void aDayWithOnlyARefundHasANegativeNetTotal() throws Exception {
        LocalDate d = nextDay();
        when(source.linesBetween(any(), any())).thenReturn(List.of(refundOf(capture(5000), 3000)));
        generate(d).andExpect(status().isCreated()).andExpect(jsonPath("$.amountMinor").value(-3000));
    }
}
