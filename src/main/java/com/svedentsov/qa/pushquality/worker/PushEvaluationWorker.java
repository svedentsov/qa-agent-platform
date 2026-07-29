package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageProcessor;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationWorkPort;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationStateMachine;
import com.svedentsov.qa.pushquality.domain.PushEvaluationStateMachine.Event;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .BatchVerdict;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .EvaluationStage;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .FindingSeverity;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .OperationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RuleFamily;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RunMetricStatus;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort
        .Stage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded-concurrency reactive poller for the durable Push Quality queue.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(PushEvaluationWorkerProperties.class)
public final class PushEvaluationWorker {

    private final PushEvaluationWorkPort jobs;
    private final PushEvaluationStageProcessor stages;
    private final PushEvaluationWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final PushQualityOperationalMetrics metrics;
    private final PushQualitySafeTelemetry telemetry;
    private final FencedLeaseRunner leaseRunner;
    private final PushEvaluationStateMachine stateMachine =
            new PushEvaluationStateMachine();
    private final AtomicInteger activeJobs = new AtomicInteger();

    @Autowired
    public PushEvaluationWorker(
            PushEvaluationWorkPort jobs,
            PushEvaluationStageProcessor stages,
            PushEvaluationWorkerProperties properties,
            PushQualityOperationalMetrics metrics,
            PushQualitySafeTelemetry telemetry
    ) {
        this(
                jobs,
                stages,
                properties,
                Clock.systemUTC(),
                "push-quality-" + UUID.randomUUID(),
                metrics,
                telemetry
        );
    }

    public PushEvaluationWorker(
            PushEvaluationWorkPort jobs,
            PushEvaluationStageProcessor stages,
            PushEvaluationWorkerProperties properties
    ) {
        this(
                jobs,
                stages,
                properties,
                Clock.systemUTC(),
                "push-quality-" + UUID.randomUUID(),
                PushQualityOperationalMetrics.noop(),
                PushQualitySafeTelemetry.noop()
        );
    }

    PushEvaluationWorker(
            PushEvaluationWorkPort jobs,
            PushEvaluationStageProcessor stages,
            PushEvaluationWorkerProperties properties,
            Clock clock,
            String leaseOwner
    ) {
        this(
                jobs,
                stages,
                properties,
                clock,
                leaseOwner,
                PushQualityOperationalMetrics.noop(),
                PushQualitySafeTelemetry.noop()
        );
    }

    PushEvaluationWorker(
            PushEvaluationWorkPort jobs,
            PushEvaluationStageProcessor stages,
            PushEvaluationWorkerProperties properties,
            Clock clock,
            String leaseOwner,
            PushQualityOperationalMetrics metrics,
            PushQualitySafeTelemetry telemetry
    ) {
        this.jobs = jobs;
        this.stages = stages;
        this.properties = properties;
        this.clock = clock;
        this.leaseOwner = leaseOwner;
        this.metrics = metrics;
        this.telemetry = telemetry;
        this.leaseRunner = new FencedLeaseRunner(metrics);
    }

    @Scheduled(
            fixedDelayString = "${app.pushquality.worker.poll-delay:PT1S}",
            initialDelayString =
                    "${app.pushquality.worker.initial-delay:PT5S}",
            scheduler = PushEvaluationWorkerSchedulingConfiguration
                    .SCHEDULER_BEAN_NAME
    )
    void schedulePoll() {
        poll().subscribe(
                ignored -> { },
                ignored -> { }
        );
    }

    Mono<Void> poll() {
        return Flux.range(0, properties.concurrency())
                .flatMap(
                        ignored -> processIfSlotAvailable(),
                        properties.concurrency()
                )
                .then();
    }

    private Mono<Boolean> processIfSlotAvailable() {
        return Mono.defer(() -> {
            if (!acquireSlot()) {
                return Mono.empty();
            }
            return processNext()
                    .onErrorReturn(false)
                    .doFinally(ignored -> activeJobs.decrementAndGet());
        });
    }

    private boolean acquireSlot() {
        while (true) {
            int active = activeJobs.get();
            if (active >= properties.concurrency()) {
                return false;
            }
            if (activeJobs.compareAndSet(active, active + 1)) {
                return true;
            }
        }
    }

    Mono<Boolean> processNext() {
        Instant claimedAt = clock.instant();
        return refreshQueueDepth()
                .then(jobs.claimNext(
                        leaseOwner,
                        claimedAt,
                        properties.leaseDuration()
                ))
                .flatMap(job -> {
                    long startedNanos = System.nanoTime();
                    Mono<Boolean> observed = telemetry.observe(
                            Operation.EVALUATION_STAGE,
                            DiagnosticContext.run(
                                    job.leaseToken(),
                                    job.runId(),
                                    job.projectId(),
                                    job.profileVersion(),
                                    telemetryStage(job.runStatus())
                            ),
                            processWithHeartbeat(job, startedNanos)
                    );
                    return observed.onErrorResume(error -> handleFailure(
                            job,
                            error,
                            startedNanos
                    ));
                })
                .defaultIfEmpty(false)
                .flatMap(processed -> refreshQueueDepth()
                        .thenReturn(processed));
    }

    private Mono<Boolean> processWithHeartbeat(
            ClaimedJob job,
            long startedNanos
    ) {
        return leaseRunner.run(
                        WorkerKind.EVALUATION,
                        properties.leaseDuration(),
                        () -> jobs.renewLease(
                                job,
                                clock.instant(),
                                properties.leaseDuration()
                        ),
                        () -> stages.process(job)
                )
                .flatMap(outcome -> completeStage(
                        job,
                        outcome,
                        startedNanos
                ));
    }

    private Mono<Boolean> completeStage(
            ClaimedJob job,
            FenceOutcome<StageOutcome> outcome,
            long startedNanos
    ) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.error(leaseLost());
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return Mono.error(outcome.failure());
        }
        if (outcome.status() == FenceStatus.EMPTY) {
            return Mono.empty();
        }
        StageOutcome stageOutcome = outcome.value();
        RunStatus nextStatus = stateMachine.next(
                job.runStatus(),
                Event.STAGE_SUCCEEDED
        );
        Instant completedAt = clock.instant();
        return jobs.advance(
                job,
                stageOutcome,
                nextStatus,
                completedAt
        ).flatMap(advanced -> {
            if (!advanced) {
                return Mono.just(false);
            }
            return databaseTimeOr(completedAt)
                    .doOnNext(databaseCompletedAt -> recordStageSuccess(
                            job,
                            stageOutcome,
                            nextStatus,
                            databaseCompletedAt,
                            startedNanos
                    ))
                    .thenReturn(true);
        });
    }

    static Duration heartbeatInterval(Duration leaseDuration) {
        return FencedLeaseRunner.heartbeatInterval(leaseDuration);
    }

    static Duration cleanupGrace(Duration leaseDuration) {
        return FencedLeaseRunner.cleanupGrace(leaseDuration);
    }

    private static StageFailure leaseLost() {
        return new StageFailure("WORKER_LEASE_LOST", true);
    }

    private Mono<Boolean> handleFailure(
            ClaimedJob job,
            Throwable error,
            long startedNanos
    ) {
        String failureCode = "STAGE_EXECUTION_FAILED";
        boolean retryable = true;
        if (error instanceof StageFailure stageFailure) {
            failureCode = stageFailure.failureCode();
            retryable = stageFailure.retryable();
        }
        if ("WORKER_LEASE_LOST".equals(failureCode)) {
            metrics.recordEvaluationDuration(
                    metricStage(job.runStatus()),
                    OperationStatus.FAILURE,
                    PushQualityOperationalMetrics.elapsed(startedNanos)
            );
            return Mono.just(false);
        }
        Instant failedAt = clock.instant();
        if (!retryable || job.attemptCount() >= properties.maxAttempts()) {
            return jobs.fail(job, failureCode, failedAt)
                    .flatMap(failed -> {
                        if (!failed) {
                            return Mono.just(false);
                        }
                        return databaseTimeOr(failedAt)
                                .doOnNext(databaseFailedAt -> {
                            metrics.recordEvaluationDuration(
                                    metricStage(job.runStatus()),
                                    OperationStatus.FAILURE,
                                    PushQualityOperationalMetrics.elapsed(
                                            startedNanos
                                    )
                            );
                            metrics.recordRunStatus(RunMetricStatus.FAILED);
                            recordOverallDuration(
                                    job,
                                    databaseFailedAt,
                                    OperationStatus.FAILURE
                            );
                                })
                                .thenReturn(true);
                    });
        }
        return jobs.retry(
                job,
                failureCode,
                retryDelay(job.attemptCount())
        ).doOnNext(retried -> {
            if (retried) {
                metrics.recordEvaluationDuration(
                        metricStage(job.runStatus()),
                        OperationStatus.RETRY,
                        PushQualityOperationalMetrics.elapsed(startedNanos)
                );
            }
        });
    }

    private Mono<Void> refreshQueueDepth() {
        return leaseRunner.observeQueue(
                WorkerKind.EVALUATION,
                jobs::queueSnapshot
        );
    }

    private Mono<Instant> databaseTimeOr(Instant fallback) {
        return Mono.defer(() -> {
            Mono<Instant> observation = jobs.databaseTime();
            if (observation == null) {
                return Mono.just(fallback);
            }
            return observation
                    .onErrorReturn(fallback)
                    .defaultIfEmpty(fallback);
        });
    }

    private void recordStageSuccess(
            ClaimedJob job,
            StageOutcome outcome,
            RunStatus nextStatus,
            Instant completedAt,
            long startedNanos
    ) {
        metrics.recordEvaluationDuration(
                metricStage(job.runStatus()),
                OperationStatus.SUCCESS,
                PushQualityOperationalMetrics.elapsed(startedNanos)
        );
        if (job.runStatus() == RunStatus.EVALUATING) {
            metrics.recordRowsProcessed(outcome.processedRows());
            recordFindings(outcome.metadata());
        }
        if (job.runStatus() == RunStatus.AGGREGATING
                && outcome.verdict() != null) {
            metrics.recordBatchVerdict(batchVerdict(outcome.verdict()));
        }
        if (nextStatus == RunStatus.COMPLETED) {
            metrics.recordRunStatus(RunMetricStatus.COMPLETED);
            recordOverallDuration(
                    job,
                    completedAt,
                    OperationStatus.SUCCESS
            );
        }
    }

    private void recordFindings(Map<String, Object> metadata) {
        Object rawCounts = metadata.get("findingCounts");
        if (!(rawCounts instanceof Map<?, ?> counts)) {
            return;
        }
        counts.forEach((rawKey, rawValue) -> {
            if (!(rawKey instanceof String key)
                    || !(rawValue instanceof Number count)
                    || count.longValue() <= 0) {
                return;
            }
            String[] components = key.split("\\|", -1);
            if (components.length != 2) {
                return;
            }
            metrics.recordFinding(
                    enumValue(
                            FindingSeverity.class,
                            components[0],
                            FindingSeverity.UNKNOWN
                    ),
                    enumValue(
                            RuleFamily.class,
                            components[1],
                            RuleFamily.UNKNOWN
                    ),
                    count.longValue()
            );
        });
    }

    private void recordOverallDuration(
            ClaimedJob job,
            Instant terminalAt,
            OperationStatus status
    ) {
        if (job.startedAt() == null || terminalAt.isBefore(job.startedAt())) {
            return;
        }
        metrics.recordEvaluationDuration(
                EvaluationStage.OVERALL,
                status,
                Duration.between(job.startedAt(), terminalAt)
        );
    }

    private static EvaluationStage metricStage(RunStatus status) {
        return switch (status) {
            case VALIDATING -> EvaluationStage.VALIDATING;
            case EVALUATING -> EvaluationStage.EVALUATING;
            case AGGREGATING -> EvaluationStage.AGGREGATING;
            default -> EvaluationStage.UNKNOWN;
        };
    }

    private static Stage telemetryStage(RunStatus status) {
        return switch (status) {
            case VALIDATING -> Stage.VALIDATING;
            case EVALUATING -> Stage.EVALUATING;
            case AGGREGATING -> Stage.AGGREGATING;
            default -> Stage.UNKNOWN;
        };
    }

    private static BatchVerdict batchVerdict(String value) {
        return enumValue(
                BatchVerdict.class,
                value,
                BatchVerdict.UNKNOWN
        );
    }

    private static <T extends Enum<T>> T enumValue(
            Class<T> type,
            String value,
            T fallback
    ) {
        try {
            return Enum.valueOf(type, value);
        } catch (RuntimeException ignored) {
            return fallback;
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
