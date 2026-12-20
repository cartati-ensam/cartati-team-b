package com.cartati.switching.routing.web;

import com.cartati.common.logging.TransactionMdc;
import com.cartati.switching.routing.dto.RefundRequest;
import com.cartati.switching.routing.dto.RefundResponse;
import com.cartati.switching.routing.service.RefundService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public Team A → Team B refund endpoint. */
@RestController
@RequestMapping("/api/switch/refunds")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public RefundResponse refund(@Valid @RequestBody RefundRequest request) {
        try (var ignored = TransactionMdc.open(request.transactionId())) {
            return refunds.refund(request);
        }
    }
}
