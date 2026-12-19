package com.cartati.switching.clearing.web;

import com.cartati.switching.clearing.domain.ClearingBatch;
import com.cartati.switching.clearing.dto.ClearingFile;
import com.cartati.switching.clearing.dto.ClearingGenerateResponse;
import com.cartati.switching.clearing.service.ClearingService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/clearing")
public class ClearingController {

    private final ClearingService clearing;

    public ClearingController(ClearingService clearing) {
        this.clearing = clearing;
    }

    /** 201 : lot créé. 200 : lot déjà généré pour cette date (même fichier). */
    @PostMapping("/generate")
    public ResponseEntity<ClearingGenerateResponse> generate(
        @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        ClearingService.Generated g = clearing.generate(date);
        ClearingBatch b = g.batch();
        return ResponseEntity.status(g.created() ? HttpStatus.CREATED : HttpStatus.OK)
            .body(new ClearingGenerateResponse(ClearingFile.fileIdFor(b.getClearingDate()), b.getClearingDate(),
                b.getCreatedAt(), b.getCurrency(), b.getTxCount(), b.getTotalCents()));
    }
}
