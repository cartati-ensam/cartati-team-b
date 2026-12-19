package com.cartati.switching.routing;

import com.cartati.common.status.RefusalCode;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.client.FraudClient;
import com.cartati.switching.routing.client.IssuerClient;
import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.dto.FraudEvaluationRequest;
import com.cartati.switching.routing.dto.FraudEvaluationResponse;
import com.cartati.switching.routing.exception.UnknownBinException;
import com.cartati.switching.routing.service.BinRoutingService;
import com.cartati.switching.routing.service.IssuerRoute;
import com.cartati.switching.routing.service.ReversalService;
import com.cartati.switching.routing.service.SwitchAuthorizationService;
import com.cartati.switching.routing.service.TransactionJournalService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SwitchAuthorizationServiceTest {

    private static final String TEST_PAN_HASH_KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final String OTHER_PAN_HASH_KEY = Base64.getEncoder().encodeToString(
            "fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8));

    @Mock
    private BinRoutingService binRoutingService;
    @Mock
    private FraudClient fraudClient;
    @Mock
    private IssuerClient issuerClient;
    @Mock
    private ReversalService reversalService;
    @Mock
    private TransactionJournalService journal;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void routesByBinCallsFraudThenIssuerAndKeepsTransactionId() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = request(transactionId, "4970101234561234");
        IssuerRoute route = new IssuerRoute(UUID.randomUUID(), "http://issuer-a", 2000);
        AuthorizationResponse issuerResponse = new AuthorizationResponse(
                transactionId, TransactionStatus.AUTORISEE, null, "AUTH-1",
                "497010******1234", Instant.now());

        when(binRoutingService.route("497010")).thenReturn(route);
        when(journal.openTransaction(eq(transactionId), eq(transactionId.toString()), eq("acquirer-service"),
                eq(route.issuerId()), eq(1250L), eq("497010"), eq("497010******1234")))
                .thenReturn(new SwitchTransactionEntity(transactionId, transactionId.toString(),
                        "acquirer-service", route.issuerId(), 1250L, "497010",
                        "497010******1234", request.requestedAt(), request.requestedAt()));
        when(fraudClient.evaluate(any(FraudEvaluationRequest.class)))
                .thenReturn(new FraudEvaluationResponse(transactionId, "ALLOW", "NO_RULE_MATCH"));
        when(issuerClient.authorize(route, request)).thenReturn(issuerResponse);

        AuthorizationResponse actual = service().authorize(request, null);

        assertThat(actual).isEqualTo(issuerResponse);
        ArgumentCaptor<FraudEvaluationRequest> fraudRequest = ArgumentCaptor.forClass(FraudEvaluationRequest.class);
        verify(fraudClient).evaluate(fraudRequest.capture());
        assertThat(fraudRequest.getValue().transactionId()).isEqualTo(transactionId);
        assertThat(fraudRequest.getValue().panHash()).hasSize(64).doesNotContain(request.pan());
        verify(issuerClient).authorize(route, request);
        verify(journal).completeTransaction(transactionId, TransactionStatus.AUTORISEE,
                null, "ALLOW", issuerResponse.respondedAt());
    }

    @Test
    void usesAStableKeyedPanHashAndDifferentKeysProduceDifferentHashes() {
        String pan = "4970101234561234";
        UUID firstTransactionId = UUID.randomUUID();
        UUID secondTransactionId = UUID.randomUUID();
        UUID thirdTransactionId = UUID.randomUUID();
        IssuerRoute route = new IssuerRoute(UUID.randomUUID(), "http://issuer-a", 2000);

        when(binRoutingService.route("497010")).thenReturn(route);
        when(journal.openTransaction(any(), any(), any(), any(), anyLong(), any(), any()))
                .thenAnswer(invocation -> {
                    UUID transactionId = invocation.getArgument(0);
                    Instant now = Instant.now();
                    return new SwitchTransactionEntity(transactionId, transactionId.toString(),
                            "acquirer-service", route.issuerId(), 1250L, "497010",
                            "497010******1234", now, now);
                });
        when(fraudClient.evaluate(any(FraudEvaluationRequest.class)))
                .thenAnswer(invocation -> {
                    FraudEvaluationRequest fraudRequest = invocation.getArgument(0);
                    return new FraudEvaluationResponse(fraudRequest.transactionId(), "ALLOW", "NO_RULE_MATCH");
                });
        when(issuerClient.authorize(any(), any()))
                .thenAnswer(invocation -> {
                    AuthorizationRequest authorizationRequest = invocation.getArgument(1);
                    return new AuthorizationResponse(authorizationRequest.transactionId(),
                            TransactionStatus.AUTORISEE, null, "AUTH-1",
                            "497010******1234", Instant.now());
                });

        service(TEST_PAN_HASH_KEY).authorize(request(firstTransactionId, pan), null);
        service(TEST_PAN_HASH_KEY).authorize(request(secondTransactionId, pan), null);
        service(OTHER_PAN_HASH_KEY).authorize(request(thirdTransactionId, pan), null);

        ArgumentCaptor<FraudEvaluationRequest> fraudRequests =
                ArgumentCaptor.forClass(FraudEvaluationRequest.class);
        verify(fraudClient, times(3)).evaluate(fraudRequests.capture());
        List<String> hashes = fraudRequests.getAllValues().stream()
                .map(FraudEvaluationRequest::panHash)
                .toList();

        assertThat(hashes.get(0)).isEqualTo(hashes.get(1));
        assertThat(hashes.get(0)).isNotEqualTo(hashes.get(2));
        assertThat(hashes).allSatisfy(hash -> assertThat(hash)
                .matches("^[0-9a-f]{64}$")
                .doesNotContain(pan));
    }

    @Test
    void unknownBinReturnsCarteInconnueWithoutCallingDownstreamServices() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = request(transactionId, "4979991234561234");
        when(binRoutingService.route("497999")).thenThrow(new UnknownBinException("497999"));

        AuthorizationResponse response = service().authorize(request, null);

        assertThat(response.transactionId()).isEqualTo(transactionId);
        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo(RefusalCode.CARTE_INCONNUE);
        assertThat(response.maskedPan()).isEqualTo("497999******1234");
        verify(fraudClient, never()).evaluate(any());
        verify(issuerClient, never()).authorize(any(), any());
        verify(journal).openTransaction(eq(transactionId), eq(transactionId.toString()),
                eq("acquirer-service"), isNull(), eq(1250L), eq("497999"), eq("497999******1234"));
        verify(journal).completeTransaction(eq(transactionId), eq(TransactionStatus.REFUSEE),
                eq(RefusalCode.CARTE_INCONNUE), isNull(), any(Instant.class));
    }

    @Test
    void fraudDenyIsReturnedAsSuspicionFraudeAndIssuerIsNotCalled() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = request(transactionId, "4970101234561234");
        IssuerRoute route = new IssuerRoute(UUID.randomUUID(), "http://issuer-a", 2000);
        when(binRoutingService.route("497010")).thenReturn(route);
        when(journal.openTransaction(any(), any(), any(), any(), anyLong(), any(), any()))
                .thenReturn(new SwitchTransactionEntity(transactionId, transactionId.toString(),
                        "acquirer-service", route.issuerId(), 1250L, "497010",
                        "497010******1234", request.requestedAt(), request.requestedAt()));
        when(fraudClient.evaluate(any(FraudEvaluationRequest.class)))
                .thenReturn(new FraudEvaluationResponse(transactionId, "DENY", "FREQUENCY_EXCEEDED"));

        AuthorizationResponse response = service().authorize(request, "acquirer-a");

        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo(RefusalCode.SUSPICION_FRAUDE);
        verify(issuerClient, never()).authorize(any(), any());
        verify(journal).completeTransaction(eq(transactionId), eq(TransactionStatus.REFUSEE),
                eq(RefusalCode.SUSPICION_FRAUDE), eq("DENY"), any(Instant.class));
    }

    @Test
    void issuerCircuitOpenRefusesWithoutSendingAReversal() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = request(transactionId, "4970101234561234");
        IssuerRoute route = new IssuerRoute(UUID.randomUUID(), "http://issuer-a", 2000);
        when(binRoutingService.route("497010")).thenReturn(route);
        when(journal.openTransaction(any(), any(), any(), any(), anyLong(), any(), any()))
                .thenReturn(new SwitchTransactionEntity(transactionId, transactionId.toString(),
                        "acquirer-service", route.issuerId(), 1250L, "497010",
                        "497010******1234", request.requestedAt(), request.requestedAt()));
        when(fraudClient.evaluate(any(FraudEvaluationRequest.class)))
                .thenReturn(new FraudEvaluationResponse(transactionId, "ALLOW", "NO_RULE_MATCH"));
        when(issuerClient.authorize(route, request))
                .thenThrow(new RestClientException("circuit open"));

        AuthorizationResponse response = service().authorize(request, null);

        assertThat(response.status()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(response.refusalCode()).isEqualTo(RefusalCode.BANQUE_INDISPONIBLE);
        verify(reversalService, never()).reverseAfterAuthorizationTimeout(any(), any());
    }

    private SwitchAuthorizationService service() {
        return service(TEST_PAN_HASH_KEY);
    }

    private SwitchAuthorizationService service(String panHashKey) {
        return new SwitchAuthorizationService(binRoutingService, fraudClient, issuerClient, reversalService, journal,
                objectMapper, panHashKey);
    }

    private static AuthorizationRequest request(UUID transactionId, String pan) {
        return new AuthorizationRequest(transactionId, 1250L, "MAD", pan, "12/27", "123", null,
                AuthorizationRequest.Channel.TERMINAL, "M-001", "MA", Instant.parse("2026-12-17T10:00:00Z"));
    }
}
