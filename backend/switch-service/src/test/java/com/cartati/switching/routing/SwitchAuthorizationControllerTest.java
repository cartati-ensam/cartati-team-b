package com.cartati.switching.routing;

import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.service.CaptureService;
import com.cartati.switching.routing.service.SwitchAuthorizationService;
import com.cartati.switching.routing.web.SwitchAuthorizationController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SwitchAuthorizationController.class)
class SwitchAuthorizationControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockBean
    private SwitchAuthorizationService authorizations;

    @MockBean
    private CaptureService captures;

    @Test
    void exposesThePublicSwitchAuthorizationEndpoint() throws Exception {
        UUID transactionId = UUID.randomUUID();
        when(authorizations.authorize(any(), isNull())).thenReturn(new AuthorizationResponse(
                transactionId, TransactionStatus.AUTORISEE, null, "AUTH-1",
                "497010******1234", Instant.parse("2026-12-17T10:00:01Z")));

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").value("AUTH-1"))
                .andExpect(jsonPath("$.maskedPan").value("497010******1234"));

        verify(authorizations).authorize(any(), isNull());
    }

    @Test
    void rejectsAnInvalidPanBeforeCallingTheService() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mvc.perform(post("/api/switch/authorizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(transactionId).replace("4970101234561234", "497010")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void exposesTheReadOnlyTransactionStatusEndpoint() throws Exception {
        UUID transactionId = UUID.randomUUID();
        when(authorizations.getAuthorizationStatus(transactionId)).thenReturn(new AuthorizationResponse(
                transactionId, TransactionStatus.OTP_REQUIRED, null, null,
                "497010******1234", Instant.parse("2026-12-17T10:00:01Z")));

        mvc.perform(get("/api/switch/authorizations/{transactionId}", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("OTP_REQUIRED"));

        verify(authorizations).getAuthorizationStatus(transactionId);
    }

    @Test
    void exposesThePublicReversalEndpoint() throws Exception {
        UUID transactionId = UUID.randomUUID();
        when(authorizations.reverse(transactionId)).thenReturn(new AuthorizationResponse(
                transactionId, TransactionStatus.ANNULEE, null, null,
                "497010******1234", Instant.parse("2026-12-17T10:00:01Z")));

        mvc.perform(post("/api/switch/authorizations/{transactionId}/reversal", transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("ANNULEE"));

        verify(authorizations).reverse(transactionId);
    }

    private static String body(UUID transactionId) {
        return """
                {
                  "transactionId": "%s",
                  "amountMinor": 1250,
                  "currency": "MAD",
                  "pan": "4970101234561234",
                  "expiry": "12/27",
                  "cvv": "123",
                  "channel": "TERMINAL",
                  "merchantId": "M-001",
                  "merchantCountry": "MA",
                  "requestedAt": "2026-12-17T10:00:00Z"
                }
                """.formatted(transactionId);
    }
}
