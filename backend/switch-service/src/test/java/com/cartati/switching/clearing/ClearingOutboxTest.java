package com.cartati.switching.clearing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.messaging.EventPublisher;
import com.cartati.switching.clearing.service.ClearingLine;
import com.cartati.switching.clearing.service.ClearingOutbox;
import com.cartati.switching.clearing.service.ClearingSource;
import java.time.LocalDate;
import java.util.List;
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
class ClearingOutboxTest {

    private static final String AUTH = "Bearer test-token";
    private static final AtomicInteger DAY = new AtomicInteger(400);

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
    @Autowired ClearingOutbox outbox;
    @MockBean ClearingSource source;
    @MockBean EventPublisher publisher;

    @BeforeEach
    void clean() {
        jdbc.update("delete from outbox_events where event_type = 'clearing.file.ready'");
        reset(publisher);
    }

    private static LocalDate nextDay() { return LocalDate.of(2025, 1, 1).plusDays(DAY.incrementAndGet() % 300); }

    private static ClearingLine capture(long amount) {
        UUID id = UUID.randomUUID();
        return new ClearingLine(id, id, ItemType.CAPTURE, "4970********1234", amount, "ACQ01", "ISS01");
    }

    private int generate(LocalDate d, List<ClearingLine> lines) throws Exception {
        when(source.linesBetween(any(), any())).thenReturn(lines);
        return mvc.perform(post("/api/clearing/generate").param("date", d.toString()).header("Authorization", AUTH))
            .andReturn().getResponse().getStatus();
    }

    private int events(String where) {
        return jdbc.queryForObject("select count(*) from outbox_events where event_type = 'clearing.file.ready' " + where, Integer.class);
    }

    @Test
    void generationRecordsExactlyOneEventAndNeverTwo() throws Exception {
        LocalDate d = nextDay();
        assertThat(generate(d, List.of(capture(1000)))).isEqualTo(201);
        assertThat(generate(d, List.of(capture(1000)))).isEqualTo(200);        // même date : pas de 2e événement
        assertThat(events("")).isEqualTo(1);
    }

    @Test
    void aFailedGenerationRecordsNoEvent() throws Exception {
        UUID id = UUID.randomUUID();
        int s = generate(nextDay(), List.of(new ClearingLine(id, id, ItemType.CAPTURE, "4970100000001234", 1000, "A", "I")));
        assertThat(s).isEqualTo(500);
        assertThat(events("")).isZero();
    }

    @Test
    void pendingEventsArePublishedOnceAndMarked() throws Exception {
        generate(nextDay(), List.of(capture(1000)));
        doNothing().when(publisher).publish(anyString(), anyString(), any());

        assertThat(outbox.publishPending()).isEqualTo(1);
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(publisher).publish(eq("clearing.file.ready"), anyString(), body.capture());
        assertThat(new String(body.getValue())).contains("\"fileId\":\"CLR-").doesNotContain("maskedPan");
        assertThat(events("and published_at is not null")).isEqualTo(1);

        assertThat(outbox.publishPending()).isZero();                           // rien à renvoyer
        verify(publisher, times(1)).publish(anyString(), anyString(), any());
    }

    @Test
    void theMessageIdIsTheEventIdSoConsumersCanDeduplicate() throws Exception {
        generate(nextDay(), List.of(capture(1000)));
        outbox.publishPending();
        ArgumentCaptor<String> messageId = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(publisher).publish(anyString(), messageId.capture(), body.capture());
        assertThat(new String(body.getValue())).contains(messageId.getValue());
        assertThat(UUID.fromString(messageId.getValue())).isNotNull();
    }

    @Test
    void aBrokerFailureKeepsTheEventForTheNextAttempt() throws Exception {
        generate(nextDay(), List.of(capture(1000)));
        doThrow(new IllegalStateException("broker down")).when(publisher).publish(anyString(), anyString(), any());
        assertThat(outbox.publishPending()).isZero();
        assertThat(events("and published_at is null")).isEqualTo(1);

        doNothing().when(publisher).publish(anyString(), anyString(), any());
        assertThat(outbox.publishPending()).isEqualTo(1);                       // le relais réessaie
        assertThat(events("and published_at is null")).isZero();
    }

    @Test
    void eventsAreSentInOrderAndAFailureStopsTheQueue() throws Exception {
        generate(nextDay(), List.of(capture(1)));
        generate(nextDay(), List.of(capture(2)));
        doNothing().doThrow(new IllegalStateException("down")).when(publisher).publish(anyString(), anyString(), any());
        assertThat(outbox.publishPending()).isEqualTo(1);                       // le 2e échoue, on s'arrête
        assertThat(events("and published_at is null")).isEqualTo(1);
    }
}
