package com.cartati.switching.routing.service;

import com.cartati.switching.routing.domain.FaultRuleEntity;
import com.cartati.switching.routing.domain.FaultRuleMode;
import com.cartati.switching.routing.domain.MessageDirection;
import com.cartati.switching.routing.dto.FaultModeState;
import com.cartati.switching.routing.dto.FaultSettingRequest;
import com.cartati.switching.routing.dto.FaultSettingView;
import com.cartati.switching.routing.dto.FaultType;
import com.cartati.switching.routing.dto.JournalPage;
import com.cartati.switching.routing.exception.FaultSettingException;
import com.cartati.switching.routing.repository.FaultRuleRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Stores and reads the global fault-mode state used by the routing module.
 *
 * <p>Every change is an append-only row in the existing {@code fault_rules} table. The newest
 * row for each mode is the current value, which keeps the activation audit trail intact.</p>
 */
@Service
public class FaultModeService {

    private static final Logger LOG = LoggerFactory.getLogger(FaultModeService.class);
    private static final int DEFAULT_SLOW_DELAY_MS = 4_000;
    private static final List<FaultType> FAULT_ORDER = List.of(
            FaultType.BANQUE_LENTE,
            FaultType.BANQUE_INDISPONIBLE,
            FaultType.REPONSE_PERDUE,
            FaultType.MESSAGE_DUPLIQUE);

    private final FaultRuleRepository faultRuleRepository;
    private final TransactionJournalService journal;
    private final ObjectMapper objectMapper;
    private final ObservationRegistry observationRegistry;

    public FaultModeService(FaultRuleRepository faultRuleRepository,
                            TransactionJournalService journal,
                            ObjectMapper objectMapper,
                            ObjectProvider<ObservationRegistry> observationRegistry) {
        this.faultRuleRepository = faultRuleRepository;
        this.journal = journal;
        this.objectMapper = objectMapper;
        this.observationRegistry = observationRegistry.getIfAvailable(ObservationRegistry::create);
    }

    @Transactional(readOnly = true)
    public FaultModeState state() {
        LatestRules latest = latestRules();
        List<FaultSettingView> faults = FAULT_ORDER.stream()
                .map(type -> view(type, latest.rules().get(type)))
                .toList();
        return new FaultModeState(faults, latest.updatedAt());
    }

    @Transactional(readOnly = true)
    public FaultSnapshot snapshot() {
        LatestRules latest = latestRules();
        Map<FaultType, FaultSetting> settings = new EnumMap<>(FaultType.class);
        for (FaultType type : FAULT_ORDER) {
            FaultRuleEntity rule = latest.rules().get(type);
            boolean enabled = isCurrentlyEnabled(rule);
            settings.put(type, new FaultSetting(enabled,
                    enabled && type == FaultType.BANQUE_LENTE ? rule.getDelayMs() : 0));
        }
        return new FaultSnapshot(settings);
    }

    @Transactional(readOnly = true)
    public JournalPage journal(UUID transactionId,
                               com.cartati.common.status.TransactionStatus status,
                               Pageable pageable) {
        return journal.findJournal(transactionId, status, pageable);
    }

    @Transactional
    public FaultModeState set(FaultType type, FaultSettingRequest request, UUID activatedBy) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(activatedBy, "activatedBy");

        boolean enabled = Boolean.TRUE.equals(request.enabled());
        int delayMs = databaseDelay(type, request.delayMs());
        FaultRuleMode mode = FaultRuleMode.from(type);
        Instant now = Instant.now();
        faultRuleRepository.save(new FaultRuleEntity(
                UUID.randomUUID(), mode, null, delayMs, enabled, activatedBy, null, now));
        LOG.info("fault mode changed fault={} enabled={} delayMs={} activatedBy={}",
                type, enabled, enabled && type == FaultType.BANQUE_LENTE ? delayMs : 0, activatedBy);
        return state();
    }

    @Transactional
    public FaultModeState reset(UUID activatedBy) {
        Objects.requireNonNull(activatedBy, "activatedBy");
        Instant now = Instant.now();
        for (int index = 0; index < FAULT_ORDER.size(); index++) {
            FaultType type = FAULT_ORDER.get(index);
            faultRuleRepository.save(new FaultRuleEntity(
                    UUID.randomUUID(), FaultRuleMode.from(type), null,
                    0,
                    false, activatedBy, null, now.plusMillis(index)));
        }
        LOG.info("fault modes reset activatedBy={}", activatedBy);
        return state();
    }

    /**
     * Records each active fault in the application log and as a child observation of the
     * current payment trace. The transaction id is already present in the MDC; it is also
     * attached as a high-cardinality trace attribute for teacher diagnostics.
     */
    public void recordAppliedFaults(FaultSnapshot snapshot, UUID transactionId) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(transactionId, "transactionId");
        snapshot.settings().forEach((type, setting) -> {
            if (!setting.enabled()) {
                return;
            }
            Observation.createNotStarted("switch.fault", observationRegistry)
                    .lowCardinalityKeyValue("fault", type.name())
                    .highCardinalityKeyValue("transactionId", transactionId.toString())
                    .observe(() -> LOG.warn("fault={} applied to issuer authorization", type));
            journal.recordMessage(transactionId, MessageDirection.OUTBOUND,
                    "fault.applied", "switch", objectMapper.createObjectNode()
                            .put("fault", type.name()), null);
        });
    }

    private LatestRules latestRules() {
        Map<FaultType, FaultRuleEntity> latest = new EnumMap<>(FaultType.class);
        Instant updatedAt = null;
        for (FaultRuleEntity rule : faultRuleRepository.findByIssuerIdIsNullOrderByCreatedAtDescIdDesc()) {
            latest.putIfAbsent(rule.getMode().faultType(), rule);
            if (updatedAt == null || rule.getCreatedAt().isAfter(updatedAt)) {
                updatedAt = rule.getCreatedAt();
            }
        }
        return new LatestRules(latest, updatedAt);
    }

    private FaultSettingView view(FaultType type, FaultRuleEntity rule) {
        boolean enabled = isCurrentlyEnabled(rule);
        int delayMs = enabled && type == FaultType.BANQUE_LENTE ? rule.getDelayMs() : 0;
        return new FaultSettingView(type, enabled, delayMs);
    }

    private static boolean isCurrentlyEnabled(FaultRuleEntity rule) {
        return rule != null
                && rule.isEnabled()
                && (rule.getExpiresAt() == null || rule.getExpiresAt().isAfter(Instant.now()));
    }

    private static int databaseDelay(FaultType type, Integer requestedDelayMs) {
        if (requestedDelayMs != null && (requestedDelayMs < 0 || requestedDelayMs > 10_000)) {
            throw new FaultSettingException("delayMs must be between 0 and 10000");
        }
        if (type != FaultType.BANQUE_LENTE) {
            return 0;
        }
        if (requestedDelayMs == null) {
            return DEFAULT_SLOW_DELAY_MS;
        }
        return requestedDelayMs;
    }

    public record FaultSetting(boolean enabled, int delayMs) {
    }

    public record FaultSnapshot(Map<FaultType, FaultSetting> settings) {
        public FaultSnapshot {
            settings = Map.copyOf(settings);
        }

        public boolean enabled(FaultType type) {
            FaultSetting setting = settings.get(type);
            return setting != null && setting.enabled();
        }

        public int delayMs(FaultType type) {
            FaultSetting setting = settings.get(type);
            return setting == null ? 0 : setting.delayMs();
        }
    }

    private record LatestRules(Map<FaultType, FaultRuleEntity> rules, Instant updatedAt) {
    }
}
