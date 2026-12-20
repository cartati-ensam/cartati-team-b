package com.cartati.switching.routing.web;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.switching.routing.dto.AuthorizationRequest;
import com.cartati.switching.routing.dto.AuthorizationResponse;
import com.cartati.switching.routing.service.CaptureService;
import com.cartati.switching.routing.service.SwitchAuthorizationService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Public Team A → Team B authorization endpoint. */
@RestController
@RequestMapping("/api/switch/authorizations")
public class SwitchAuthorizationController {

    private final SwitchAuthorizationService authorizations;
    private final CaptureService captures;

    public SwitchAuthorizationController(SwitchAuthorizationService authorizations,
                                         CaptureService captures) {
        this.authorizations = authorizations;
        this.captures = captures;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizationResponse authorize(
            @Valid @RequestBody AuthorizationRequest request,
            @RequestHeader(name = "X-Acquirer-Id", required = false) String acquirerId) {
        try (var ignored = TransactionMdc.open(request.transactionId())) {
            return authorizations.authorize(request, acquirerId);
        }
    }

    @PostMapping(path = "/{transactionId}/capture",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizationResponse capture(@PathVariable UUID transactionId) {
        return captures.capture(transactionId);
    }

    @GetMapping(path = "/{transactionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizationResponse status(@PathVariable UUID transactionId) {
        return authorizations.getAuthorizationStatus(transactionId);
    }

    @PostMapping(path = "/{transactionId}/reversal",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizationResponse reverse(@PathVariable UUID transactionId) {
        return authorizations.reverse(transactionId);
    }
}
