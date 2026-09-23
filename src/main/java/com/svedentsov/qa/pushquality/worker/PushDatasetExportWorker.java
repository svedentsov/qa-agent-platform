package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushExportFailure;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.WorkerKind;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ClaimedExport;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportProcessor;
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
 * Bounded worker for durable async dataset exports.
 */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.dataset-export-worker",
    name = "enabled",
    havingValue = "true"
)
@EnableConfigurationProperties(PushDatasetExportWorkerProperties.class)
public final class PushDatasetExportWorker {

    private final PushDatasetExportPort exports;
    private final PushDatasetExportProcessor processor;
    private final PushDatasetExportWorkerProperties properties;
    private final PushQualitySafeTelemetry telemetry;
    private final PushWorkerLeaseMetricsPort leaseMetrics;
    private final FencedLeaseRunner leases;
    private final Clock clock;
    private final String leaseOwner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushDatasetExportWorker(
        PushDatasetExportPort exports,
        PushDatasetExportProcessor processor,
        PushDatasetExportWorkerProperties properties,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
            exports,
            processor,
            properties,
            telemetry,
            leaseMetrics,
            Clock.systemUTC(),
            "push-quality-dataset-export-" + UUID.randomUUID()
        );
    }

    PushDatasetExportWorker(
        PushDatasetExportPort exports,
        PushDatasetExportProcessor processor,
        PushDatasetExportWorkerProperties properties,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics,
        Clock clock,
        String leaseOwner
    ) {
        this.exports = Objects.requireNonNull(exports, "exports");
        this.processor = Objects.requireNonNull(processor, "processor");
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
                "dataset export leaseOwner is required and bounded"
            );
        }
        this.leaseOwner = leaseOwner;
    }

    @Scheduled(
        fixedDelayString =
            "${app.pushquality.dataset-export-worker.poll-delay:PT1S}",
        initialDelayString =
            "${app.pushquality.dataset-export-worker.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return processBatch(properties.batchSize())
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false))
                .then();
        });
    }

    Mono<Boolean> processNext() {
        return observeQueue()
            .then(exports.claimNext(
                leaseOwner,
                clock.instant(),
                properties.leaseDuration()
            ))
            .flatMap(claimed -> telemetry.observe(
                    Operation.EXPORT,
                    DiagnosticContext.run(
                        claimed.leaseToken(),
                        claimed.job().datasetId(),
                        claimed.job().projectId(),
                        0,
                        Stage.EXPORT
                    ),
                    processWithHeartbeat(claimed)
                )
                .onErrorResume(error -> handleFailure(
                    claimed,
                    error
                ).thenReturn(true)))
            .defaultIfEmpty(false)
            .flatMap(processed -> observeQueue().thenReturn(processed));
    }

    private Mono<Boolean> processWithHeartbeat(ClaimedExport claimed) {
        return leases.run(
                WorkerKind.DATASET_EXPORT,
                properties.leaseDuration(),
                () -> exports.renewLease(
                    claimed,
                    clock.instant(),
                    properties.leaseDuration()
                ),
                () -> processor.process(claimed)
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

    private Mono<Boolean> handleFailure(
        ClaimedExport claimed,
        Throwable error
    ) {
        PushExportFailure failure = error instanceof PushExportFailure typed
            ? typed
            : new PushExportFailure(
                "PUSH_DATASET_EXPORT_GENERATION_FAILED",
                true,
                "Dataset export worker failed"
            );
        if (failure.retryable()
            && claimed.attemptCount() < properties.maxAttempts()) {
            return exports.retry(
                claimed,
                failure.failureCode(),
                retryDelay(claimed.attemptCount()),
                clock.instant()
            );
        }
        leaseMetrics.recordLeaseEvent(
            WorkerKind.DATASET_EXPORT,
            PushWorkerLeaseMetricsPort.LeaseEvent.RETRY_EXHAUSTED
        );
        return exports.fail(
            claimed,
            failure.failureCode(),
            clock.instant()
        );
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
            WorkerKind.DATASET_EXPORT,
            exports::queueSnapshot
        );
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
