package com.cartati.switching.clearing.web;

import com.cartati.switching.clearing.domain.ClearingBatch;
import com.cartati.switching.clearing.dto.ClearingFile;
import com.cartati.switching.clearing.dto.ClearingGenerateResponse;
import com.cartati.switching.clearing.exception.ClearingException;
import com.cartati.switching.clearing.service.ClearingFileRenderer;
import com.cartati.switching.clearing.service.ClearingFileService;
import com.cartati.switching.clearing.service.ClearingService;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/clearing")
public class ClearingController {

    private final ClearingService clearing;
    private final ClearingFileService files;
    private final ClearingFileRenderer renderer;

    public ClearingController(ClearingService clearing, ClearingFileService files, ClearingFileRenderer renderer) {
        this.clearing = clearing;
        this.files = files;
        this.renderer = renderer;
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

    /** Mêmes octets à chaque appel. X-Content-SHA256 = ETag = "sha256" de l'événement clearing.file.ready. */
    @GetMapping("/files/{date}")
    public ResponseEntity<byte[]> download(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        ClearingFile file = files.findByDate(date).orElseThrow(() -> ClearingException.fileNotFound(date));
        byte[] body = renderer.render(file);
        String sha256 = renderer.sha256(body);
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .eTag(sha256)
            .header("X-Content-SHA256", sha256)
            .cacheControl(CacheControl.noStore())
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileId() + ".json\"")
            .body(body);
    }
}
