package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunPort;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunProcessor;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.DiagnosticContext;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Operation;
import com.svedentsov.qa.pushquality.application.PushQualityTelemetryPort.Stage;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.LeaseEvent;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.WorkerKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Result;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Retry;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded poller for durable evaluator-only audit reruns. */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.worker",
    name = "enabled",
    havingValue = "true"
)
@EnableConfigurationProperties(PushEvaluationWorkerProperties.class)
public final class PushEvaluatorRerunWorker {

    private static final int EXPIRY_SWEEP_LIMIT = 100;

    private final PushEvaluatorRerunPort operations;
    private final PushEvaluatorRerunProcessor processor;
    private final PushEvaluationWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final PushQualitySafeTelemetry telemetry;
    private final PushWorkerLeaseMetricsPort leaseMetrics;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicInteger activeTargets = new AtomicInteger();

    @Autowired
    public PushEvaluatorRerunWorker(
        PushEvaluatorRerunPort operations,
        PushEvaluatorRerunProcessor processor,
        PushEvaluationWorkerProperties properties,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
            operations,
            processor,
            properties,
            Clock.systemUTC(),
            "push-quality-evaluator-rerun-" + UUID.randomUUID(),
            telemetry,
            leaseMetrics
        );
    }

    PushEvaluatorRerunWorker(
        PushEvaluatorRerunPort operations,
        PushEvaluatorRerunProcessor processor,
        PushEvaluationWorkerProperties properties,
        Clock clock,
        String leaseOwner,
        PushQualitySafeTelemetry telemetry,
        PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this.operations = operations;
        this.processor = processor;
        this.properties = properties;
        this.clock = clock;
        this.leaseOwner = leaseOwner;
        this.telemetry = telemetry;
        this.leaseMetrics = leaseMetrics;
        this.leaseRunner = new FencedLeaseRunner(leaseMetrics);
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.worker.poll-delay:PT1S}",
        initialDelayString = "${app.pushquality.worker.initial-delay:PT5S}",
        scheduler = PushEvaluationWorkerSchedulingConfiguration
            .SCHEDULER_BEAN_NAME
    )
    Mono<Void> schedulePoll() {
        return poll();
    }

    Mono<Void> poll() {
        return Flux.range(0, properties.concurrency())
            .flatMap(ignored -> processIfSlotAvailable(), properties.concurrency())
            .then();
    }

    private Mono<Boolean> processIfSlotAvailable() {
        return Mono.defer(() -> {
            if (!acquireSlot()) {
                return Mono.empty();
            }
            return processNext()
                .doFinally(ignored -> activeTargets.decrementAndGet());
        });
    }

    private boolean acquireSlot() {
        while (true) {
            int active = activeTargets.get();
            if (active >= properties.concurrency()) {
                return false;
            }
            if (activeTargets.compareAndSet(active, active + 1)) {
                return true;
            }
        }
    }

    Mono<Boolean> processNext() {
        Instant claimedAt = clock.instant();
        return expireDueTargets(claimedAt)
            .then(observeQueue())
            .then(Mono.defer(() -> operations.claimNext(
                    leaseOwner,
                    claimedAt,
                    properties.leaseDuration()
                )))
            .flatMap(target -> telemetry.observe(
                    Operation.EVALUATION_STAGE,
                    DiagnosticContext.run(
                        target.leaseToken(),
                        target.sourceRunId(),
                        target.projectId(),
                        target.evaluatorVersion(),
                        Stage.EVALUATING
                    ),
                    processWithHeartbeat(target)
                )
                .onErrorResume(error -> handleFailure(target, error)))
            .defaultIfEmpty(false)
            .flatMap(processed -> observeQueue().thenReturn(processed));
    }

    private Mono<Integer> expireDueTargets(Instant observedAt) {
        return Mono.defer(() -> operations.expireDueTargets(
                observedAt,
                EXPIRY_SWEEP_LIMIT
            ))
            .defaultIfEmpty(0);
    }

    private Mono<Boolean> processWithHeartbeat(ClaimedTarget target) {
        return leaseRunner.run(
                WorkerKind.EVALUATOR_RERUN,
                properties.leaseDuration(),
                () -> operations.renewLease(
                    target,
                    clock.instant(),
                    properties.leaseDuration()
                ),
                () -> processor.process(target)
            )
            .flatMap(outcome -> complete(target, outcome));
    }

    private Mono<Boolean> complete(
        ClaimedTarget target,
        FenceOutcome<EvaluatorResultEnvelope> outcome
    ) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.just(false);
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return Mono.error(outcome.failure());
        }
        if (outcome.status() == FenceStatus.EMPTY) {
            return Mono.empty();
        }
        return operations.complete(
            target,
            new Result(outcome.value(), clock.instant())
        );
    }

    private Mono<Boolean> handleFailure(
        ClaimedTarget target,
        Throwable error
    ) {
        String failureCode = "EVALUATOR_RERUN_EXECUTION_FAILED";
        boolean retryable = true;
        if (error instanceof StageFailure failure) {
            failureCode = failure.failureCode();
            retryable = failure.retryable();
        }
        Instant occurredAt = clock.instant();
        if (!retryable || target.attemptNumber() >= properties.maxAttempts()) {
            if (retryable) {
                leaseMetrics.recordLeaseEvent(
                    WorkerKind.EVALUATOR_RERUN,
                    LeaseEvent.RETRY_EXHAUSTED
                );
            }
            return operations.fail(target, failureCode, occurredAt);
        }
        return operations.scheduleRetry(
            target,
            new Retry(
                failureCode,
                retryDelay(target.attemptNumber()),
                occurredAt
            )
        );
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
            WorkerKind.EVALUATOR_RERUN,
            operations::queueSnapshot
        );
    }

    private Duration retryDelay(int attemptNumber) {
        long multiplier = 1L << Math.min(
            20,
            Math.max(0, attemptNumber - 1)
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
