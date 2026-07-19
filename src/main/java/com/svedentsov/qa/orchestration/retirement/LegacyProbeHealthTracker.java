package com.svedentsov.qa.orchestration.retirement;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** In-memory monotonic failure counters used to make the next durable interval incomplete. */
@Component
public final class LegacyProbeHealthTracker {

    private final Clock clock;
    private final Map<ProbeKey, MutableHealth> health = new HashMap<>();

    public LegacyProbeHealthTracker(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public synchronized void recordDeliveryFailure(
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        recordDeliveryFailure(binding, clock.instant());
    }

    synchronized void recordDeliveryFailure(
        LegacyRuntimeProbeCatalog.ProbeBinding binding,
        Instant failedAt
    ) {
        ProbeKey key = key(binding);
        MutableHealth value = health.computeIfAbsent(key, ignored -> new MutableHealth());
        value.failureCount++;
        value.lastFailureAt = Objects.requireNonNull(failedAt, "failedAt");
    }

    public synchronized ProbeHealthSnapshot snapshot(
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        MutableHealth value = health.get(key(binding));
        return value == null
            ? new ProbeHealthSnapshot(0, null)
            : new ProbeHealthSnapshot(value.failureCount, value.lastFailureAt);
    }

    private ProbeKey key(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        Objects.requireNonNull(binding, "binding");
        return new ProbeKey(binding.entrypointId(), binding.probeId());
    }

    public record ProbeHealthSnapshot(long failureCount, Instant lastFailureAt) {
        public ProbeHealthSnapshot {
            if (failureCount < 0) {
                throw new IllegalArgumentException("failureCount must not be negative");
            }
        }
    }

    private record ProbeKey(String entrypointId, String probeId) {
    }

    private static final class MutableHealth {
        private long failureCount;
        private Instant lastFailureAt;
    }
}
