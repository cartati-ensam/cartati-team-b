package com.cartati.switching.routing.web;

import com.cartati.switching.routing.dto.FaultModeState;
import com.cartati.switching.routing.dto.JournalPage;
import com.cartati.switching.routing.dto.FaultSettingRequest;
import com.cartati.switching.routing.dto.FaultType;
import com.cartati.common.status.TransactionStatus;
import com.cartati.switching.routing.exception.FaultSettingException;
import com.cartati.switching.routing.service.FaultModeService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Teacher fault-mode contract. ENSEIGNANT access is enforced by the gateway before this
 * service is reached; X-User-Id is the gateway-provided audit identity.
 */
@RestController
@RequestMapping("/api/admin/fault-mode")
public class FaultModeController {

    private final FaultModeService faultModeService;

    public FaultModeController(FaultModeService faultModeService) {
        this.faultModeService = faultModeService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public FaultModeState getFaultMode() {
        return faultModeService.state();
    }

    @GetMapping(path = "/journal", produces = MediaType.APPLICATION_JSON_VALUE)
    public JournalPage getJournal(
            @RequestParam(required = false) UUID transactionId,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new FaultSettingException("page must be >= 0 and size must be between 1 and 100");
        }
        return faultModeService.journal(transactionId, status,
                PageRequest.of(page, size, Sort.unsorted()));
    }

    @DeleteMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public FaultModeState resetFaultMode(
            @RequestHeader(name = "X-User-Id", required = false) String userId) {
        return faultModeService.reset(parseUserId(userId));
    }

    @PutMapping(path = "/{faultType}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public FaultModeState setFault(
            @PathVariable FaultType faultType,
            @Valid @RequestBody FaultSettingRequest request,
            @RequestHeader(name = "X-User-Id", required = false) String userId) {
        return faultModeService.set(faultType, request, parseUserId(userId));
    }

    private static UUID parseUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new FaultSettingException("X-User-Id is required behind the gateway");
        }
        try {
            return UUID.fromString(userId);
        } catch (IllegalArgumentException exception) {
            throw new FaultSettingException("X-User-Id must be a UUID");
        }
    }
}
