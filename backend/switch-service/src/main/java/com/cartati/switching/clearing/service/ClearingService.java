package com.cartati.switching.clearing.service;

import com.cartati.switching.clearing.config.ClearingProperties;
import com.cartati.switching.clearing.domain.ClearingBatch;
import com.cartati.switching.clearing.exception.ClearingException;
import com.cartati.switching.clearing.repository.ClearingBatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** Pas de @Transactional ici : l'écriture est dans ClearingBatchWriter (bean séparé). */
@Service
public class ClearingService {

    private static final Logger log = LoggerFactory.getLogger(ClearingService.class);

    public record Generated(ClearingBatch batch, boolean created) {}

    private final ClearingBatchRepository batches;
    private final ClearingBatchWriter writer;
    private final ClearingSource source;
    private final ClearingProperties props;
    private final Clock clock;

    @Autowired
    public ClearingService(ClearingBatchRepository batches, ClearingBatchWriter writer,
                           ClearingSource source, ClearingProperties props) {
        this(batches, writer, source, props, Clock.systemUTC());
    }

    ClearingService(ClearingBatchRepository batches, ClearingBatchWriter writer,
                    ClearingSource source, ClearingProperties props, Clock clock) {
        this.batches = batches;
        this.writer = writer;
        this.source = source;
        this.props = props;
        this.clock = clock;
    }

    public Generated generate(LocalDate date) {
        if (date.isAfter(LocalDate.now(clock))) {
            throw ClearingException.invalidDate("date is in the future: the day is not finished");
        }
        Optional<ClearingBatch> existing = batches.findByClearingDate(date);
        if (existing.isPresent()) {
            return new Generated(existing.get(), false);          // même date = même fichier
        }

        Instant from = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<ClearingLine> lines = source.linesBetween(from, to);
        Instant generatedAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);

        try {
            ClearingBatch batch = writer.write(date, props.currency(), generatedAt, lines);
            log.info("clearing batch created date={} count={} totalCents={}", date, batch.getTxCount(), batch.getTotalCents());
            return new Generated(batch, true);
        } catch (DataIntegrityViolationException e) {
            // deux générations simultanées de la même date : la base a tranché, on renvoie le lot gagnant
            return batches.findByClearingDate(date)
                .map(b -> new Generated(b, false))
                .orElseThrow(() -> e);
        }
    }
}
