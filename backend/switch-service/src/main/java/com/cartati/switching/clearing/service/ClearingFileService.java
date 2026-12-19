package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.domain.ClearingBatch;
import com.cartati.switching.clearing.domain.ClearingItem;
import com.cartati.switching.clearing.domain.ItemType;
import com.cartati.switching.clearing.dto.ClearingFile;
import com.cartati.switching.clearing.repository.ClearingBatchRepository;
import com.cartati.switching.clearing.repository.ClearingItemRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClearingFileService {

    private final ClearingBatchRepository batches;
    private final ClearingItemRepository items;

    public ClearingFileService(ClearingBatchRepository batches, ClearingItemRepository items) {
        this.batches = batches;
        this.items = items;
    }

    /** Le fichier est reconstruit depuis la base, jamais recalculé : mêmes octets à chaque appel. */
    @Transactional(readOnly = true)
    public Optional<ClearingFile> findByDate(LocalDate date) {
        return batches.findByClearingDate(date).map(this::buildFile);
    }

    public ClearingFile buildFile(ClearingBatch batch) {
        List<ClearingItem> stored = items.findByBatchId(batch.getId()).stream()
            .sorted(Comparator.comparing((ClearingItem i) -> i.getOperationId().toString())
                .thenComparing(i -> i.getItemType().name()))
            .toList();
        if (stored.size() != batch.getTxCount()) {
            throw new IllegalStateException("batch " + batch.getId() + " is inconsistent: "
                + stored.size() + " lines for tx_count " + batch.getTxCount());
        }
        List<ClearingFile.Line> lines = stored.stream()
            .map(i -> new ClearingFile.Line(i.getTransactionId(), i.getOperationId(), i.getItemType().name(),
                i.getPanMasked(), i.getAmountCents(), i.getAcquirerId(), i.getIssuerId()))
            .toList();
        return new ClearingFile(ClearingFile.fileIdFor(batch.getClearingDate()), batch.getClearingDate(),
            batch.getCreatedAt(), batch.getCurrency(), lines,
            new ClearingFile.Totals(batch.getTxCount(), batch.getTotalCents()));
    }
}
