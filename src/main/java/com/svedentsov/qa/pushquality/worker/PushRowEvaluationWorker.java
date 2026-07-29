package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushRowEvaluationWorkPort;
import com.svedentsov.qa.pushquality.application.PushRowEvaluationProcessor;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .RetrySchedule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-item, lease-fenced poller for individual row revisions.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(PushEvaluationWorkerProperties.class)
public final class PushRowEvaluationWorker {

    private final PushRowEvaluationWorkPort jobs;
    private final PushRowEvaluationProcessor processor;
    private final PushEvaluationWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushRowEvaluationWorker(
            PushRowEvaluationWorkPort jobs,
            PushRowEvaluationProcessor processor,
            PushEvaluationWorkerProperties properties,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
                jobs,
                processor,
                properties,
                Clock.systemUTC(),
                "push-row-quality-" + UUID.randomUUID(),
                leaseMetrics
        );
    }

    PushRowEvaluationWorker(
            PushRowEvaluationWorkPort jobs,
            PushRowEvaluationProcessor processor,
            PushEvaluationWorkerProperties properties,
            Clock clock,
            String leaseOwner
    ) {
        this(
                jobs,
                processor,
                properties,
                clock,
                leaseOwner,
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushRowEvaluationWorker(
            PushRowEvaluationWorkPort jobs,
            PushRowEvaluationProcessor processor,
            PushEvaluationWorkerProperties properties,
            Clock clock,
            String leaseOwner,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this.jobs = java.util.Objects.requireNonNull(jobs, "jobs");
        this.processor = java.util.Objects.requireNonNull(
                processor,
                "processor"
        );
        this.properties = java.util.Objects.requireNonNull(
                properties,
                "properties"
        );
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.leaseOwner = java.util.Objects.requireNonNull(
                leaseOwner,
                "leaseOwner"
        );
        this.leaseRunner = new FencedLeaseRunner(
                java.util.Objects.requireNonNull(
                        leaseMetrics,
                        "leaseMetrics"
                )
        );
    }

    @Scheduled(
            fixedDelayString =
                    "${app.pushquality.worker.poll-delay:PT1S}",
            initialDelayString =
                    "${app.pushquality.worker.initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) {
                return Mono.empty();
            }
            return processNext()
                    .onErrorResume(ignored -> Mono.empty())
                    .doFinally(ignored -> polling.set(false))
                    .then();
        });
    }

    Mono<Boolean> processNext() {
        Instant claimedAt = clock.instant();
        return observeQueue().then(jobs.claimNext(
                        leaseOwner,
                        claimedAt,
                        properties.leaseDuration()
                ))
                .flatMap(this::processWithHeartbeat)
                .defaultIfEmpty(false)
                .flatMap(processed -> observeQueue()
                        .thenReturn(processed));
    }

    private Mono<Boolean> processWithHeartbeat(ClaimedJob job) {
        return leaseRunner.run(
                        WorkerKind.ROW,
                        properties.leaseDuration(),
                        () -> jobs.renewLease(
                                job,
                                clock.instant(),
                                properties.leaseDuration()
                        ),
                        () -> processor.process(job)
                )
                .flatMap(outcome -> complete(job, outcome));
    }

    private Mono<Boolean> complete(
            ClaimedJob job,
            FenceOutcome<Completion> outcome
    ) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.just(false);
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return handleFailure(job, outcome.failure());
        }
        if (outcome.status() == FenceStatus.EMPTY) {
            return Mono.just(false);
        }
        return jobs.complete(job, outcome.value())
                .defaultIfEmpty(false);
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
                WorkerKind.ROW,
                jobs::queueSnapshot
        );
    }

    private Mono<Boolean> handleFailure(
            ClaimedJob job,
            Throwable error
    ) {
        String failureCode = "ROW_EVALUATION_EXECUTION_FAILED";
        boolean retryable = true;
        if (error instanceof StageFailure stageFailure) {
            failureCode = stageFailure.failureCode();
            retryable = stageFailure.retryable();
        }
        Instant failedAt = clock.instant();
        if ("ROW_EVALUATION_LEASE_LOST".equals(failureCode)) {
            return Mono.just(false);
        }
        if (!retryable
                || job.attemptNumber() >= properties.maxAttempts()) {
            return jobs.fail(job, failureCode, failedAt)
                    .defaultIfEmpty(false);
        }
        return jobs.scheduleRetry(
                        job,
                        new RetrySchedule(
                                failureCode,
                                retryDelay(job.attemptNumber()),
                                failedAt
                        )
                )
                .defaultIfEmpty(false);
    }

    private Duration retryDelay(int attemptNumber) {
        Duration delay = properties.retryBaseDelay();
        for (int attempt = 1; attempt < attemptNumber; attempt++) {
            if (delay.compareTo(
                    properties.retryMaxDelay().dividedBy(2)
            ) > 0) {
                return properties.retryMaxDelay();
            }
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(properties.retryMaxDelay()) > 0
                ? properties.retryMaxDelay()
                : delay;
    }

    static Duration heartbeatInterval(Duration leaseDuration) {
        return FencedLeaseRunner.heartbeatInterval(leaseDuration);
    }

}
