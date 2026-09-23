package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.WorkerKind;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportRetentionPort;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetExportRetentionPort.ClaimedArtifact;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fenced PostgreSQL-only cleanup for expired dataset export artifacts.
 */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.dataset-export-retention-worker",
    name = "enabled",
    havingValue = "true"
)
@EnableConfigurationProperties(PushDatasetExportRetentionWorkerProperties.class)
public final class PushDatasetExportRetentionWorker {

    private final PushDatasetExportRetentionPort retention;
    private final PushDatasetExportRetentionWorkerProperties properties;
    private final PushQualitySafeTelemetry telemetry;
    private final PushWorkerLeaseMetricsPort leaseMetrics;
    private final FencedLeaseRunner leases;
    private final Clock clock;
    private final String leaseOwner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushDatasetExportRetentionWorker(
        PushDatasetExportRetentionPort retention,
        PushDatasetExportRetentionWorkerProperties properties,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
            retention,
            properties,
            telemetry,
            leaseMetrics,
            Clock.systemUTC(),
            "push-quality-dataset-export-retention-" + UUID.randomUUID()
        );
    }

    PushDatasetExportRetentionWorker(
        PushDatasetExportRetentionPort retention,
        PushDatasetExportRetentionWorkerProperties properties,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics,
        Clock clock,
        String leaseOwner
    ) {
        this.retention = Objects.requireNonNull(retention, "retention");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
        this.leaseMetrics = Objects.requireNonNull(
            leaseMetrics,
            "leaseMetrics"
        );
        this.leases = new FencedLeaseRunner(this.leaseMetrics);
        this.clock = Objects.requireNonNull(clock, "clock");
        if (leaseOwner == null
            || leaseOwner.isBlank()
            || leaseOwner.length() > 255) {
            throw new IllegalArgumentException(
                "dataset export retention leaseOwner is required and bounded"
            );
        }
        this.leaseOwner = leaseOwner;
    }

    @Scheduled(
        fixedDelayString =
            "${app.pushquality.dataset-export-retention-worker.cleanup-delay:PT15M}",
        initialDelayString =
            "${app.pushquality.dataset-export-retention-worker.initial-delay:PT1M}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return runCycle()
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false))
                .then();
        });
    }

    Mono<Integer> runCycle() {
        return retention.reconcileExpiredExhausted(properties.batchSize())
            .doOnNext(this::recordReconciledFailures)
            .then(processBatch(properties.batchSize()));
    }

    Mono<Boolean> processNext() {
        return observeQueue()
            .then(retention.claimNext(
                leaseOwner,
                clock.instant(),
                properties.leaseDuration()
            ))
            .flatMap(claimed -> telemetry.observe(
                    Operation.RETENTION_CLEANUP,
                    DiagnosticContext.run(
                        claimed.leaseToken(),
                        claimed.exportJobId(),
                        claimed.projectId(),
                        0,
                        Stage.RETENTION
                    ),
                    processWithHeartbeat(claimed)
                )
                .onErrorResume(error -> handleFailure(claimed)
                    .thenReturn(true)))
            .defaultIfEmpty(false)
            .flatMap(processed -> observeQueue().thenReturn(processed));
    }

    private Mono<Boolean> processWithHeartbeat(ClaimedArtifact claimed) {
        return leases.run(
                WorkerKind.DATASET_EXPORT_RETENTION,
                properties.leaseDuration(),
                () -> retention.renewLease(
                    claimed,
                    clock.instant(),
                    properties.leaseDuration()
                ),
                () -> retention.purge(claimed, clock.instant())
            )
            .flatMap(this::outcome);
    }

    private Mono<Boolean> outcome(FenceOutcome<Boolean> outcome) {
        if (outcome.status() == FenceStatus.LEASE_LOST
            || outcome.status() == FenceStatus.EMPTY) {
            return Mono.just(false);
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return Mono.error(outcome.failure());
        }
        return Mono.just(Boolean.TRUE.equals(outcome.value()));
    }

    private Mono<Boolean> handleFailure(ClaimedArtifact claimed) {
        if (claimed.attemptCount() < properties.maxAttempts()) {
            return retention.retry(
                claimed,
                retryDelay(claimed.attemptCount()),
                clock.instant()
            );
        }
        leaseMetrics.recordLeaseEvent(
            WorkerKind.DATASET_EXPORT_RETENTION,
            PushWorkerLeaseMetricsPort.LeaseEvent.RETRY_EXHAUSTED
        );
        return retention.fail(claimed, clock.instant());
    }

    private Mono<Integer> processBatch(int remaining) {
        if (remaining == 0) {
            return Mono.just(0);
        }
        return Mono.defer(this::processNext)
            .flatMap(processed -> processed
                ? processBatch(remaining - 1)
                    .map(rest -> Math.addExact(1, rest))
                : Mono.just(0));
    }

    private Mono<Void> observeQueue() {
        return leases.observeQueue(
            WorkerKind.DATASET_EXPORT_RETENTION,
            retention::queueSnapshot
        );
    }

    private void recordReconciledFailures(int reconciled) {
        for (int index = 0; index < reconciled; index++) {
            leaseMetrics.recordLeaseEvent(
                WorkerKind.DATASET_EXPORT_RETENTION,
                PushWorkerLeaseMetricsPort.LeaseEvent.RETRY_EXHAUSTED
            );
        }
    }

    private Duration retryDelay(int attemptCount) {
        long multiplier = 1L << Math.min(
            20,
            Math.max(0, attemptCount - 1)
        );
        Duration delay;
        try {
            delay = properties.retryBaseDelay().multipliedBy(multiplier);
        } catch (ArithmeticException ignored) {
            delay = properties.retryMaxDelay();
        }
        return delay.compareTo(properties.retryMaxDelay()) > 0
            ? properties.retryMaxDelay()
            : delay;
    }
}
