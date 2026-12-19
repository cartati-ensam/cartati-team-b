package com.cartati.fraud.token.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.fraud.token.service.CryptogramVerifier;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** CFL-132 : un cryptogramme n'est accepté qu'une seule fois. Tout rejeu est refusé. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class CryptogramAntiReplayTest {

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

    private String createToken() throws Exception {
        String body = mvc.perform(post("/api/tokens").contentType(MediaType.APPLICATION_JSON).content("""
                {"cardId":"%s","pan":"%s","issuerId":"ISS01","deviceId":"%s"}""".formatted(UUID.randomUUID(), PAN, DEVICE)))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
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

    /** Lance n appels en même temps (départ aligné par un verrou) et renvoie les statuts HTTP. */
    private List<Integer> parallel(int n, Callable<Integer> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch ready = new CountDownLatch(n);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                tasks.add(() -> { ready.countDown(); ready.await(); return call.call(); });
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(tasks)) statuses.add(f.get());
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aCryptogramIsAcceptedOnlyOnceAndEveryReplayIsRefused() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();

        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) {
            resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CRYPTOGRAM_REPLAYED"))
                .andExpect(jsonPath("$.pan").doesNotExist());
        }
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(1);
        assertThat(count("select count(*) from token_usage_log where token = ? and result = 'SUCCESS'", token)).isEqualTo(1);
        assertThat(count("select count(*) from token_usage_log where token = ? and result = 'REPLAY'", token)).isEqualTo(4);
    }

    @Test
    void everyNewNonceIsAccepted() throws Exception {
        String token = createToken();
        for (int i = 0; i < 5; i++) {
            resolveOk(UUID.randomUUID(), token, UUID.randomUUID().toString()).andExpect(status().isOk());
        }
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(5);
    }

    @Test
    void theSameNonceOnAnotherTokenIsAccepted() throws Exception {
        String nonce = UUID.randomUUID().toString();
        resolveOk(UUID.randomUUID(), createToken(), nonce).andExpect(status().isOk());
        resolveOk(UUID.randomUUID(), createToken(), nonce).andExpect(status().isOk());
    }

    @Test
    void theNonceIsTheKeyNotTheCryptogramText() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
        // même cryptogramme écrit en majuscules : toujours un rejeu
        resolve(UUID.randomUUID(), token, nonce, CryptogramVerifier.expected(DEVICE, token, nonce).toUpperCase())
            .andExpect(status().isConflict());
    }

    @Test
    void aWrongCryptogramNeverConsumesTheNonce() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        resolve(UUID.randomUUID(), token, nonce, "0".repeat(64)).andExpect(status().isUnprocessableEntity());
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isZero();
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
    }

    @Test
    void manySimultaneousReplaysGiveExactlyOneSuccess() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        List<Integer> statuses = parallel(8, () ->
            resolveOk(UUID.randomUUID(), token, nonce).andReturn().getResponse().getStatus());
        assertThat(statuses.stream().filter(s -> s == 200)).hasSize(1);
        assertThat(statuses.stream().filter(s -> s == 409)).hasSize(7);
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(1);
    }

    @Test
    void simultaneousRetriesOfTheSamePaymentAreNotAReplay() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        UUID tx = UUID.randomUUID();
        List<Integer> statuses = parallel(2, () -> resolveOk(tx, token, nonce).andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactly(200, 200);
        assertThat(count("select count(*) from cryptograms where token = ?", token)).isEqualTo(1);
        assertThat(count("select count(*) from token_usage_log where token = ? and result = 'SUCCESS'", token)).isEqualTo(1);
    }

    @Test
    void theDatabaseItselfRefusesADuplicateNonce() throws Exception {
        String token = createToken();
        String nonce = UUID.randomUUID().toString();
        resolveOk(UUID.randomUUID(), token, nonce).andExpect(status().isOk());
        assertThatThrownBy(() -> jdbc.update("insert into cryptograms (token, nonce) values (?, ?)", token, nonce))
            .isInstanceOf(DataIntegrityViolationException.class);
    }
}
