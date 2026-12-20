package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.domain.ClearingBatch;
import com.cartati.switching.clearing.domain.ClearingOutboxEvent;
import com.cartati.switching.clearing.dto.ClearingFile;
import com.cartati.switching.clearing.messaging.EventPublisher;
import com.cartati.switching.clearing.repository.ClearingOutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClearingOutbox {

    private static final Logger log = LoggerFactory.getLogger(ClearingOutbox.class);
    private static final int BATCH_SIZE = 50;

    private final ClearingOutboxRepository events;
    private final EventPublisher publisher;
    private final ObjectMapper mapper;
    private final ClearingFileService fileService;
    private final ClearingFileRenderer renderer;

    public ClearingOutbox(ClearingOutboxRepository events, EventPublisher publisher, ObjectMapper mapper,
                          ClearingFileService fileService, ClearingFileRenderer renderer) {
        this.events = events;
        this.publisher = publisher;
        this.mapper = mapper;
        this.fileService = fileService;
        this.renderer = renderer;
    }

    /**
     * MANDATORY : dans la transaction du lot. Pas de fichier sans événement, pas d'événement sans fichier.
     * Le SHA-256 est calculé sur les octets qu'on servira au téléchargement.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordFileReady(ClearingBatch batch) {
        ClearingFile file = fileService.buildFile(batch);
        String sha256 = renderer.sha256(renderer.render(file));
        events.save(new ClearingOutboxEvent(batch.getId().toString(), ClearingOutboxEvent.FILE_READY,
            payload(batch, file, sha256)));
    }

    /** Schéma contracts/events/clearing.file.ready.schema.json : exactement ces champs. Aucune donnée de carte. */
    private static Map<String, Object> payload(ClearingBatch b, ClearingFile f, String sha256) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("eventId", UUID.randomUUID().toString());
        p.put("eventType", ClearingOutboxEvent.FILE_READY);
        p.put("schemaVersion", "1.0");
        p.put("occurredAt", b.getCreatedAt().toString());
        p.put("fileId", f.fileId());
        p.put("businessDate", f.businessDate().toString());
        p.put("downloadPath", "/api/clearing/files/" + f.businessDate());
        p.put("transactionCount", f.totals().count());
        p.put("totalAmountMinor", f.totals().amountMinor());
        p.put("currency", f.currency());
        p.put("sha256", sha256);
        return p;
    }

    /** Publie les événements en attente, dans l'ordre. Un échec arrête la file et sera réessayé : livraison "au moins une fois". */
    @Transactional
    public int publishPending() {
        int sent = 0;
        for (ClearingOutboxEvent e : events.lockPending(BATCH_SIZE)) {
            try {
                String eventId = String.valueOf(e.getPayload().get("eventId"));
                publisher.publish(e.getEventType(), eventId, mapper.writeValueAsBytes(e.getPayload()));
                e.markPublished(Instant.now());
                sent++;
            } catch (Exception ex) {
                log.warn("clearing event not published, will retry id={} cause={} detail={}", e.getId(),
                    ex.getClass().getSimpleName(), ex.getMessage());
                break;
            }
        }
        return sent;
    }
}
