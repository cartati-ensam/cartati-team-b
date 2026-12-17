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
import com.cartati.switching.routing.service.SwitchAuthorizationService;
import com.cartati.switching.routing.service.TransactionJournalService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SwitchAuthorizationServiceTest {

    @Mock
    private BinRoutingService binRoutingService;
    @Mock
    private FraudClient fraudClient;
    @Mock
    private IssuerClient issuerClient;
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

    private SwitchAuthorizationService service() {
        return new SwitchAuthorizationService(binRoutingService, fraudClient, issuerClient, journal, objectMapper);
    }

    private static AuthorizationRequest request(UUID transactionId, String pan) {
        return new AuthorizationRequest(transactionId, 1250L, "MAD", pan, "12/27", "123", null,
                AuthorizationRequest.Channel.TERMINAL, "M-001", "MA", Instant.parse("2026-12-17T10:00:00Z"));
    }
}
