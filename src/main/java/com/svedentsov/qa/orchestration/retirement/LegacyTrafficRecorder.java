package com.svedentsov.qa.orchestration.retirement;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/**
 * Instrumentation boundary for actual calls and short continuous-observation intervals.
 * Coverage cannot start until the exact catalog entry explicitly declares a connected probe.
 */
@Component
public final class LegacyTrafficRecorder {

    private final RegistrySnapshot registry;
    private final LegacyRetirementEvidenceRepository repository;
    private final LegacyRetirementHashing hashing;

    @Autowired
    public LegacyTrafficRecorder(LegacyRetirementEvidenceRepository repository) {
        this(LegacyEntrypointRegistry.current(), repository, new LegacyRetirementHashing());
    }

    LegacyTrafficRecorder(
        RegistrySnapshot registry,
        LegacyRetirementEvidenceRepository repository,
        LegacyRetirementHashing hashing
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
    }

    public Mono<TrafficReceipt> recordCall(
        String entrypointId,
        String probeId,
        String consumerStableId,
        String correlationStableId,
        Instant occurredAt,
        String idempotencyKey
    ) {
        LegacyEntrypoint entry = registry.requireEntry(entrypointId);
        if (!entry.requiresTraffic() || entry.probeStatus() != ProbeStatus.CONNECTED) {
            return Mono.error(new IllegalStateException(
                "Entrypoint has no connected runtime traffic probe: " + entrypointId));
        }
        String exactProbeId = probeId == null ? "" : probeId.trim();
        if (!entry.requiredProbeIds().contains(exactProbeId)) {
            return Mono.error(new IllegalArgumentException(
                "The probe is not declared for this catalog entry: " + probeId));
        }
        TrafficObservation observation = new TrafficObservation(
            UUID.randomUUID(),
            registry.manifestHash(),
            entrypointId,
            exactProbeId,
            hashing.sha256("consumer:" + stableOrUnknown(consumerStableId)),
            hashing.sha256("correlation:" + stableOrUnknown(correlationStableId)),
            Objects.requireNonNull(occurredAt, "occurredAt"),
            idempotencyKey);
        return repository.appendRegistry(registry)
            .then(repository.appendTraffic(observation));
    }

    public Mono<CoverageReceipt> recordCoverage(
        String entrypointId,
        String probeId,
        String probeVersion,
        Instant startedAt,
        Instant endedAt,
        CoverageStatus status,
        long failedEventCount,
        String idempotencyKey
    ) {
        LegacyEntrypoint entry = registry.requireEntry(entrypointId);
        if (!entry.requiresTraffic() || entry.probeStatus() != ProbeStatus.CONNECTED) {
            return Mono.error(new IllegalStateException(
                "The exact catalog entry has no connected traffic probe: " + entrypointId));
        }
        if (probeId == null || !entry.requiredProbeIds().contains(probeId.trim())) {
            return Mono.error(new IllegalArgumentException(
                "The probe is not declared for this catalog entry: " + probeId));
        }
        CoverageInterval interval = new CoverageInterval(
            UUID.randomUUID(),
            registry.manifestHash(),
            entrypointId,
            probeId,
            probeVersion,
            startedAt,
            endedAt,
            status,
            failedEventCount,
            idempotencyKey);
        return repository.appendRegistry(registry)
            .then(repository.appendCoverage(interval));
    }

    private String stableOrUnknown(String value) {
        return value == null || value.isBlank() ? "unknown" : value.trim();
    }
}
