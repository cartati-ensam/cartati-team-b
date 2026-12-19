package com.cartati.fraud.token.web;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.fraud.token.service.CryptogramVerifier;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;


@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class TokenApiTest {

    private static final String PAN = "4970100000001234";
    private static final String DEVICE = "device-abc-1";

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

    private static String nonce() { return UUID.randomUUID().toString(); }

    private ResultActions create(String pan) throws Exception {
        return mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"%s","issuerId":"ISS01","deviceId":"%s"}""".formatted(UUID.randomUUID(), pan, DEVICE)));
    }

    private String createToken() throws Exception {
        String body = create(PAN).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions resolve(UUID tx, String token, String nonce, String cryptogram) throws Exception {
        return mvc.perform(post("/api/tokens/resolve").contentType(MediaType.APPLICATION_JSON).content("""
                {"transactionId":"%s","token":"%s","nonce":"%s","cryptogram":"%s"}""".formatted(tx, token, nonce, cryptogram)));
    }

    private ResultActions resolveOk(UUID tx, String token, String nonce) throws Exception {
        return resolve(tx, token, nonce, CryptogramVerifier.expected(DEVICE, token, nonce));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void createReturnsTokenAndNeverThePan() throws Exception {
        String body = create(PAN).andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(PAN);
        Instant expiresAt = Instant.parse(JsonPath.read(body, "$.expiresAt"));
        assertThat(expiresAt).isAfter(Instant.now().plus(Duration.ofDays(300)));
    }

    @Test
    void panIsEncryptedInTheDatabase() throws Exception {
        String token = createToken();
        byte[] stored = jdbc.queryForObject("select pan_encrypted from tokens where token = ?", byte[].class, token);
        assertThat(new String(stored, ISO_8859_1)).doesNotContain(PAN);
        assertThat(stored.length).isGreaterThan(PAN.length());
    }

    @Test
    void resolveReturnsTheRealPan() throws Exception {
        String token = createToken();
        UUID tx = UUID.randomUUID();
        resolveOk(tx, token, nonce()).andExpect(status().isOk())
            .andExpect(jsonPath("$.transactionId").value(tx.toString()))
            .andExpect(jsonPath("$.pan").value(PAN))
            .andExpect(jsonPath("$.issuerId").value("ISS01"));
    }

    @Test
    void sameTransactionRetryGivesTheSameAnswer() throws Exception {
        String token = createToken();
        UUID tx = UUID.randomUUID();
        String nonce = nonce();
        for (int i = 0; i < 3; i++) {
            resolveOk(tx, token, nonce).andExpect(status().isOk()).andExpect(jsonPath("$.pan").value(PAN));
        }
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(1);
    }

    @Test
    void sameCryptogramForAnotherTransactionIsReplay() throws Exception {
        String token = createToken();
        String nonce = nonce();
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CRYPTOGRAM_REPLAYED"));
    }

    @Test
    void sameTransactionWithAnotherTokenIsConflict() throws Exception {
        UUID tx = UUID.randomUUID();
        resolveOk(tx, createToken(), nonce()).andExpect(status().isOk());
        resolveOk(tx, createToken(), nonce()).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void wrongCryptogramIsRefusedAndTheNonceIsNotConsumed() throws Exception {
        String token = createToken();
        String nonce = nonce();
        resolve(UUID.randomUUID(), token, nonce, "0".repeat(64)).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("CRYPTOGRAM_INVALID"));
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
    }

    @Test
    void unknownTokenIs404() throws Exception {
        resolve(UUID.randomUUID(), "unknown-token", nonce(), "0".repeat(64)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("TOKEN_UNKNOWN"));
    }

    @Test
    void revokedTokenIsRefused() throws Exception {
        String token = createToken();
        mvc.perform(post("/api/tokens/{t}/revoke", token)).andExpect(status().isNoContent());
        resolveOk(UUID.randomUUID(), token, nonce()).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
    }

    @Test
    void revokeIsIdempotentAndUnknownIs404() throws Exception {
        String token = createToken();
        mvc.perform(post("/api/tokens/{t}/revoke", token)).andExpect(status().isNoContent());
        mvc.perform(post("/api/tokens/{t}/revoke", token)).andExpect(status().isNoContent());
        mvc.perform(post("/api/tokens/{t}/revoke", "nope")).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("TOKEN_UNKNOWN"));
    }

    @Test
    void expiredTokenIsRefused() throws Exception {
        String token = createToken();
        jdbc.update("update tokens set expires_at = now() - interval '1 day' where token = ?", token);
        resolveOk(UUID.randomUUID(), token, nonce()).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
    }

    @Test
    void invalidCreateRequestIs400() throws Exception {
        create("not-a-pan").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.instance").doesNotExist());
    }

    @Test
    void twoSimultaneousPaymentsWithTheSameCryptogramGiveExactlyOneSuccess() throws Exception {
        String token = createToken();
        String nonce = nonce();
        Callable<Integer> pay = () -> resolveOk(UUID.randomUUID(), token, nonce).andReturn().getResponse().getStatus();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = pool.invokeAll(List.of(pay, pay));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(1);
    }

    @Test
    void everyResolutionIsJournaled() throws Exception {
        String token = createToken();
        String nonce = nonce();
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isConflict());
        resolve(UUID.randomUUID(), "journal-unknown", nonce(), "0".repeat(64)).andExpect(status().isNotFound());
        assertThat(count("select count(*) from token_usage_log where token = ? and result = 'SUCCESS'", token)).isEqualTo(1);
        assertThat(count("select count(*) from token_usage_log where token = ? and result = 'REPLAY'", token)).isEqualTo(1);
        assertThat(count("select count(*) from token_usage_log where token = 'journal-unknown' and result = 'UNKNOWN_TOKEN'")).isEqualTo(1);
    }

    @Test
    void noCardNumberInLogs(CapturedOutput output) throws Exception {
        String token = createToken();
        resolveOk(UUID.randomUUID(), token, nonce()).andExpect(status().isOk());
        assertThat(output.getAll()).doesNotContain(PAN);
    }
}
