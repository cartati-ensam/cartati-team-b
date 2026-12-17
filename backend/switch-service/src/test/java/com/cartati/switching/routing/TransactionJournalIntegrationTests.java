package com.cartati.switching.routing;

import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.domain.SwitchMessageEntity;
import com.cartati.switching.routing.service.TransactionJournalService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "management.tracing.enabled=false"
})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class TransactionJournalIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TransactionJournalService journal;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void journalsMessagesAndSearchesByTransactionId(CapturedOutput output) throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID issuerId = UUID.randomUUID();
        String rawPan = "4970101234561234";

        jdbcTemplate.update(
                "INSERT INTO issuers (id, name, base_url, timeout_ms) VALUES (?, ?, ?, ?)",
                issuerId, "issuer-test", "http://issuer.test", 2000);

        journal.openTransaction(transactionId, "idem-" + transactionId, "acquirer-a", issuerId,
                1250, "497010", "497010******1234");

        var request = objectMapper.readTree("""
                {
                  "transactionId": "%s",
                  "amountMinor": 1250,
                  "pan": "%s",
                  "cvv": "737",
                  "otp": "482915"
                }
                """.formatted(transactionId, rawPan));
        journal.recordMessage(transactionId, MessageDirection.INBOUND,
                "authorization.request", "acquirer", request, 12);
        journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                "authorization.request", "issuer", request, 34);

        var messages = journal.findMessages(transactionId);

        assertThat(messages).hasSize(2)
                .extracting(SwitchMessageEntity::getTransactionId)
                .containsOnly(transactionId);
        assertThat(messages.get(0).getDirection()).isEqualTo(MessageDirection.INBOUND);
        assertThat(messages.get(1).getDirection()).isEqualTo(MessageDirection.OUTBOUND);
        assertThat(messages.get(0).getPayloadMasked().toString())
                .contains("497010******1234")
                .contains("\"cvv\":\"***\"")
                .contains("\"otp\":\"***\"")
                .doesNotContain(rawPan)
                .doesNotContain("737")
                .doesNotContain("482915");
        assertThat(output.getOut())
                .contains("tx=" + transactionId)
                .doesNotContain(rawPan)
                .doesNotContain("\"cvv\":\"737\"")
                .doesNotContain("\"otp\":\"482915\"");
    }
}
