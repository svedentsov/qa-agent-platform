package com.svedentsov.qa.orchestration.retirement;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Persists short real-time coverage intervals and waits for every write to finish. */
@Component
public final class LegacyProbeCoverageScheduler {

    private static final int WRITE_CONCURRENCY = 4;
    private static final Duration SCHEDULED_RUN_TIMEOUT = Duration.ofMinutes(2);

    private final LegacyRuntimeProbeCatalog catalog;
    private final LegacyProbeWiringVerifier wiringVerifier;
    private final LegacyProbeCoverageCoordinator coordinator;
    private final LegacyProbeHealthTracker healthTracker;
    private final LegacyTrafficRecorder recorder;
    private final Clock clock;

    @Autowired
    public LegacyProbeCoverageScheduler(
        LegacyProbeWiringVerifier wiringVerifier,
        LegacyProbeCoverageCoordinator coordinator,
        LegacyProbeHealthTracker healthTracker,
        LegacyTrafficRecorder recorder,
        Clock clock
    ) {
        this(
            LegacyRuntimeProbeCatalog.current(),
            wiringVerifier,
            coordinator,
            healthTracker,
            recorder,
            clock);
    }

    LegacyProbeCoverageScheduler(
        LegacyRuntimeProbeCatalog catalog,
        LegacyProbeWiringVerifier wiringVerifier,
        LegacyProbeCoverageCoordinator coordinator,
        LegacyProbeHealthTracker healthTracker,
        LegacyTrafficRecorder recorder,
        Clock clock
    ) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.wiringVerifier = Objects.requireNonNull(wiringVerifier, "wiringVerifier");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.healthTracker = Objects.requireNonNull(healthTracker, "healthTracker");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Scheduled(
        fixedDelayString = "${orchestration.retirement.probe-interval-ms:300000}",
        initialDelayString = "${orchestration.retirement.probe-initial-delay-ms:300000}"
    )
    public Mono<Void> persistCoverageIntervals() {
        // Spring re-subscribes to the Publisher returned by a reactive scheduled method.
        // Build a new coverage run for every subscription instead of reusing drafts that
        // may already have been stored by the preceding scheduled execution.
        return Mono.defer(() -> runOnce(clock.instant())
            .timeout(SCHEDULED_RUN_TIMEOUT)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Legacy probe coverage run produced no report")))
            .flatMap(report -> report.failedWrites() > 0
                ? Mono.error(new IllegalStateException(
                    "Legacy probe coverage has " + report.failedWrites()
                        + " failed durable writes; those intervals remain incomplete"))
                : Mono.empty()));
    }

    Mono<CoverageRunReport> runOnce(Instant now) {
        Instant observedAt = Objects.requireNonNull(now, "now");
        List<LegacyProbeCoverageCoordinator.CoverageDraft> drafts = catalog.bindings().stream()
            .map(binding -> coordinator.prepare(
                binding,
                safeWiringStatus(binding),
                observedAt))
            .flatMap(java.util.Optional::stream)
            .toList();
        return Flux.fromIterable(drafts)
            .flatMap(this::store, WRITE_CONCURRENCY)
            .collectList()
            .map(results -> new CoverageRunReport(observedAt, results));
    }

    private LegacyProbeWiringVerifier.ProbeWiringStatus safeWiringStatus(
        LegacyRuntimeProbeCatalog.ProbeBinding binding
    ) {
        try {
            return wiringVerifier.verify(binding);
        } catch (Throwable error) {
            healthTracker.recordDeliveryFailure(binding);
            return LegacyProbeWiringVerifier.ProbeWiringStatus.unhealthy(
                "Live probe wiring verification failed: " + error.getClass().getSimpleName());
        }
    }

    private Mono<CoverageWriteResult> store(
        LegacyProbeCoverageCoordinator.CoverageDraft draft
    ) {
        AtomicBoolean finished = new AtomicBoolean();
        return Mono.defer(() -> recorder.recordCoverage(
                draft.binding().entrypointId(),
                draft.binding().probeId(),
                LegacyRuntimeProbeCatalog.PROBE_VERSION,
                draft.startedAt(),
                draft.endedAt(),
                draft.status(),
                draft.failedEventCount(),
                draft.idempotencyKey()))
            .map(receipt -> {
                coordinator.confirmStored(draft);
                finished.set(true);
                return CoverageWriteResult.stored(draft, receipt.createdNew());
            })
            .onErrorResume(error -> {
                if (finished.compareAndSet(false, true)) {
                    healthTracker.recordDeliveryFailure(draft.binding());
                    coordinator.keepForRetry(draft);
                }
                return Mono.just(CoverageWriteResult.failed(draft, error));
            })
            .doOnCancel(() -> {
                if (finished.compareAndSet(false, true)) {
                    healthTracker.recordDeliveryFailure(draft.binding());
                    coordinator.keepForRetry(draft);
                }
            });
    }

    public record CoverageRunReport(
        Instant observedAt,
        List<CoverageWriteResult> writes
    ) {
        public CoverageRunReport {
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
            writes = List.copyOf(Objects.requireNonNull(writes, "writes"));
        }

        public long failedWrites() {
            return writes.stream().filter(write -> !write.stored()).count();
        }
    }

    public record CoverageWriteResult(
        String entrypointId,
        String probeId,
        boolean stored,
        boolean createdNew,
        String failureType
    ) {
        static CoverageWriteResult stored(
            LegacyProbeCoverageCoordinator.CoverageDraft draft,
            boolean createdNew
        ) {
            return new CoverageWriteResult(
                draft.binding().entrypointId(),
                draft.binding().probeId(),
                true,
                createdNew,
                "");
        }

        static CoverageWriteResult failed(
            LegacyProbeCoverageCoordinator.CoverageDraft draft,
            Throwable error
        ) {
            return new CoverageWriteResult(
                draft.binding().entrypointId(),
                draft.binding().probeId(),
                false,
                false,
                error == null ? "Unknown" : error.getClass().getSimpleName());
        }
    }
}
