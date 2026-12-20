package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.domain.*;
import com.cartati.switching.clearing.repository.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClearingBatchWriter {

    private static final Pattern MASKED_PAN = Pattern.compile("^[0-9]{4,6}\\*+[0-9]{4}$");

    private final ClearingBatchRepository batches;
    private final ClearingItemRepository items;
    private final ClearingOutbox outbox;                                          // AJOUT 1

    public ClearingBatchWriter(ClearingBatchRepository batches, ClearingItemRepository items,
                               ClearingOutbox outbox) {                           // AJOUT 2
        this.batches = batches;
        this.items = items;
        this.outbox = outbox;
    }

    /**
     * Lot + lignes + événement dans UNE transaction. Tout est validé AVANT d'écrire.
     * Les messages d'erreur ne contiennent jamais de numéro de carte.
     */
    @Transactional
    public ClearingBatch write(LocalDate date, String currency, Instant generatedAt, List<ClearingLine> lines) {
        validate(lines);
        List<ClearingLine> sorted = lines.stream()
            .sorted(Comparator.comparing((ClearingLine l) -> l.operationId().toString())
                .thenComparing(l -> l.type().name()))
            .toList();
        long net = 0;
        for (ClearingLine l : sorted) {
            net += (l.type() == ItemType.CAPTURE) ? l.amountCents() : -l.amountCents();
        }
        ClearingBatch batch = new ClearingBatch(UUID.randomUUID(), date, currency, sorted.size(), net, generatedAt);
        batches.saveAndFlush(batch);                 // UNIQUE (clearing_date) : l'erreur remonte ici
        items.saveAll(sorted.stream().map(l -> new ClearingItem(batch.getId(), l)).toList());
        items.flush();                               // UNIQUE (operation_id, item_type)
        outbox.recordFileReady(batch);               // AJOUT 3 : dans la même transaction
        return batch;
    }

    private static void validate(List<ClearingLine> lines) {
        Set<String> seen = new HashSet<>();
        for (ClearingLine l : lines) {
            String ref = "transaction " + l.transactionId();
            if (l.amountCents() < 1) {
                throw new IllegalStateException("amount must be >= 1 cent, " + ref);
            }
            if (l.type() == ItemType.CAPTURE && !l.transactionId().equals(l.operationId())) {
                throw new IllegalStateException("a CAPTURE must have operationId = transactionId, " + ref);
            }
            if (l.maskedPan() == null || !MASKED_PAN.matcher(l.maskedPan()).matches()) {
                throw new IllegalStateException("card number is not masked, " + ref);
            }
            if (l.acquirerId() == null || l.acquirerId().isBlank() || l.issuerId() == null || l.issuerId().isBlank()) {
                throw new IllegalStateException("acquirerId and issuerId are required, " + ref);
            }
            if (!seen.add(l.operationId() + "/" + l.type())) {
                throw new IllegalStateException("duplicate line (operationId, type), " + ref);
            }
        }
    }
}
