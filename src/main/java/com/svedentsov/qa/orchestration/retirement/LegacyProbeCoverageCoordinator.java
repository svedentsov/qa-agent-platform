package com.svedentsov.qa.orchestration.retirement;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.CoverageStatus;

/**
 * Builds short coverage drafts. It never stretches a late tick and never acknowledges delivery
 * failures until the corresponding incomplete interval has actually been stored.
 */
@Component
public final class LegacyProbeCoverageCoordinator {

    public static final Duration EXPECTED_HEALTHY_INTERVAL = Duration.ofMinutes(6);
    public static final Duration MAX_DURABLE_INTERVAL = Duration.ofMinutes(10);
    public static final Duration MAX_PENDING_RETRY_AGE = Duration.ofMinutes(9);

    private final LegacyRuntimeProbeCatalog catalog;
    private final LegacyProbeHealthTracker healthTracker;
    private final LegacyRetirementHashing hashing;
    private final Instant observationStartedAt;
    private final Map<ProbeKey, Cursor> cursors = new HashMap<>();

    @Autowired
    public LegacyProbeCoverageCoordinator(
        LegacyProbeHealthTracker healthTracker,
        Clock clock
    ) {
        this(
            LegacyRuntimeProbeCatalog.current(),
            healthTracker,
            new LegacyRetirementHashing(),
            Objects.requireNonNull(clock, "clock").instant());
    }

    LegacyProbeCoverageCoordinator(
        LegacyRuntimeProbeCatalog catalog,
        LegacyProbeHealthTracker healthTracker,
        LegacyRetirementHashing hashing,
        Instant observationStartedAt
    ) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.healthTracker = Objects.requireNonNull(healthTracker, "healthTracker");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.observationStartedAt = Objects.requireNonNull(
            observationStartedAt, "observationStartedAt");
    }

    public synchronized Optional<CoverageDraft> prepare(
        LegacyRuntimeProbeCatalog.ProbeBinding binding,
        LegacyProbeWiringVerifier.ProbeWiringStatus wiring,
        Instant now
    ) {
        requireCatalogBinding(binding);
        Objects.requireNonNull(wiring, "wiring");
        Instant endedAt = Objects.requireNonNull(now, "now");
        ProbeKey key = new ProbeKey(binding.entrypointId(), binding.probeId());
        Cursor cursor = cursors.computeIfAbsent(
            key, ignored -> new Cursor(observationStartedAt));

        if (cursor.pending != null) {
            Duration pendingAge = Duration.between(cursor.pending.endedAt(), endedAt);
            if (!pendingAge.isNegative()
                && pendingAge.compareTo(MAX_PENDING_RETRY_AGE) <= 0) {
                return Optional.of(cursor.pending);
            }
            cursor.pending = null;
            cursor.previousWiringHealthy = false;
        }

        if (!endedAt.isAfter(cursor.lastStoredEnd)) {
            return Optional.empty();
        }
        Duration elapsed = Duration.between(cursor.lastStoredEnd, endedAt);
        boolean late = elapsed.compareTo(EXPECTED_HEALTHY_INTERVAL) > 0;
        Instant startedAt = elapsed.compareTo(MAX_DURABLE_INTERVAL) > 0
            ? endedAt.minus(MAX_DURABLE_INTERVAL)
            : cursor.lastStoredEnd;

        LegacyProbeHealthTracker.ProbeHealthSnapshot health = healthTracker.snapshot(binding);
        long failures = Math.max(0, health.failureCount() - cursor.acknowledgedFailureCount);
        CoverageStatus status = cursor.previousWiringHealthy
            && wiring.healthy()
            && !late
            && failures == 0
            ? CoverageStatus.COMPLETE
            : CoverageStatus.INCOMPLETE;
        String material = binding.entrypointId()
            + "\n" + binding.probeId()
            + "\n" + startedAt
            + "\n" + endedAt
            + "\n" + status
            + "\n" + failures;
        CoverageDraft draft = new CoverageDraft(
            binding,
            startedAt,
            endedAt,
            status,
            failures,
            "legacy-probe-coverage:" + hashing.sha256(material),
            health.failureCount(),
            wiring.healthy(),
            late,
            wiring.detail());
        cursor.pending = draft;
        return Optional.of(draft);
    }

    public synchronized void confirmStored(CoverageDraft draft) {
        Cursor cursor = requirePending(draft);
        cursor.lastStoredEnd = draft.endedAt();
        cursor.previousWiringHealthy = draft.wiringHealthyAtEnd();
        cursor.acknowledgedFailureCount = Math.max(
            cursor.acknowledgedFailureCount, draft.failureSequenceSnapshot());
        cursor.pending = null;
    }

    public synchronized void keepForRetry(CoverageDraft draft) {
        requirePending(draft);
    }

    private Cursor requirePending(CoverageDraft draft) {
        Objects.requireNonNull(draft, "draft");
        ProbeKey key = new ProbeKey(draft.binding().entrypointId(), draft.binding().probeId());
        Cursor cursor = cursors.get(key);
        if (cursor == null || !draft.equals(cursor.pending)) {
            throw new IllegalStateException("Coverage draft is not the current exact pending write");
        }
        return cursor;
    }

    private void requireCatalogBinding(LegacyRuntimeProbeCatalog.ProbeBinding binding) {
        Objects.requireNonNull(binding, "binding");
        LegacyRuntimeProbeCatalog.ProbeBinding registered = catalog.requireBinding(
            binding.entrypointId());
        if (!registered.equals(binding)) {
            throw new IllegalArgumentException("Coverage binding differs from the executable catalog");
        }
    }

    public record CoverageDraft(
        LegacyRuntimeProbeCatalog.ProbeBinding binding,
        Instant startedAt,
        Instant endedAt,
        CoverageStatus status,
        long failedEventCount,
        String idempotencyKey,
        long failureSequenceSnapshot,
        boolean wiringHealthyAtEnd,
        boolean late,
        String wiringDetail
    ) {
        public CoverageDraft {
            binding = Objects.requireNonNull(binding, "binding");
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            endedAt = Objects.requireNonNull(endedAt, "endedAt");
            status = Objects.requireNonNull(status, "status");
            idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey");
            wiringDetail = wiringDetail == null ? "" : wiringDetail.trim();
            if (!endedAt.isAfter(startedAt)) {
                throw new IllegalArgumentException("Coverage draft must have positive duration");
            }
            if (Duration.between(startedAt, endedAt).compareTo(MAX_DURABLE_INTERVAL) > 0) {
                throw new IllegalArgumentException("Coverage draft is longer than ten minutes");
            }
            if (failedEventCount < 0 || failureSequenceSnapshot < failedEventCount) {
                throw new IllegalArgumentException("Coverage failure counters are invalid");
            }
            if (status == CoverageStatus.COMPLETE
                && (failedEventCount != 0 || !wiringHealthyAtEnd || late)) {
                throw new IllegalArgumentException("Complete coverage must be healthy, timely and error-free");
            }
        }
    }

    private record ProbeKey(String entrypointId, String probeId) {
    }

    private static final class Cursor {
        private Instant lastStoredEnd;
        private boolean previousWiringHealthy;
        private long acknowledgedFailureCount;
        private CoverageDraft pending;

        private Cursor(Instant observationStartedAt) {
            this.lastStoredEnd = observationStartedAt;
        }
    }
}
