package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.PushRetentionFailure;
import com.svedentsov.qa.pushquality.application.PushRetentionPort;
import com.svedentsov.qa.pushquality.application.PushRetentionProcessor;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceOutcome;
import com.svedentsov.qa.pushquality.application.FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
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
 * Fifteen-minute bounded poller for the durable retention queue.
 */
@Component
@ConditionalOnProperty(
        prefix = "app.pushquality.retention-worker",
        name = "enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(PushRetentionWorkerProperties.class)
public final class PushRetentionWorker {

    private final PushRetentionPort retention;
    private final PushRetentionProcessor processor;
    private final PushRetentionWorkerProperties properties;
    private final Clock clock;
    private final String leaseOwner;
    private final FencedLeaseRunner leaseRunner;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushRetentionWorker(
            PushRetentionPort retention,
            PushRetentionProcessor processor,
            PushRetentionWorkerProperties properties,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this(
                retention,
                processor,
                properties,
                Clock.systemUTC(),
                "push-quality-retention-" + UUID.randomUUID(),
                leaseMetrics
        );
    }

    PushRetentionWorker(
            PushRetentionPort retention,
            PushRetentionProcessor processor,
            PushRetentionWorkerProperties properties,
            Clock clock,
            String leaseOwner
    ) {
        this(
                retention,
                processor,
                properties,
                clock,
                leaseOwner,
                PushWorkerLeaseMetricsPort.noop()
        );
    }

    PushRetentionWorker(
            PushRetentionPort retention,
            PushRetentionProcessor processor,
            PushRetentionWorkerProperties properties,
            Clock clock,
            String leaseOwner,
            PushWorkerLeaseMetricsPort leaseMetrics
    ) {
        this.retention = Objects.requireNonNull(retention, "retention");
        this.processor = Objects.requireNonNull(processor, "processor");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (leaseOwner == null
                || leaseOwner.isBlank()
                || leaseOwner.length() > 160) {
            throw new IllegalArgumentException(
                    "retention leaseOwner is required and bounded"
            );
        }
        this.leaseOwner = leaseOwner;
        this.leaseRunner = new FencedLeaseRunner(
                Objects.requireNonNull(leaseMetrics, "leaseMetrics")
        );
    }

    @Scheduled(
            fixedDelayString =
                    "${app.pushquality.retention-worker.cleanup-delay:PT15M}",
            initialDelayString =
                    "${app.pushquality.retention-worker.initial-delay:PT1M}"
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
        return processor.syncDue(properties.batchSize())
                .then(processClaims())
                .flatMap(processed -> processor.scavengeOrphans(
                                properties.orphanGrace(),
                                properties.batchSize(),
                                properties.artifactPageSize()
                        )
                        .map(orphans -> processed + orphans));
    }

    Mono<Boolean> processNext() {
        return observeQueue().then(retention.claimNext(
                        leaseOwner,
                        clock.instant(),
                        properties.leaseDuration()
                ))
                .flatMap(work -> leaseRunner.run(
                                WorkerKind.RETENTION,
                                properties.leaseDuration(),
                                () -> retention.renewLease(
                                        work,
                                        clock.instant(),
                                        properties.leaseDuration()
                                ),
                                () -> processor.process(
                                        work,
                                        properties.artifactPageSize(),
                                        properties.leaseDuration()
                                )
                        )
                        .flatMap(outcome -> complete(work, outcome))
                        // A claim was consumed even when its retry CAS lost;
                        // continue the bounded cycle so one stale item cannot
                        // starve unrelated retention resources.
                        .thenReturn(true))
                .defaultIfEmpty(false)
                .flatMap(processed -> observeQueue()
                        .thenReturn(processed));
    }

    private Mono<Void> complete(
            ClaimedWork work,
            FenceOutcome<Boolean> outcome
    ) {
        if (outcome.status() == FenceStatus.LEASE_LOST) {
            return Mono.empty();
        }
        if (outcome.status() == FenceStatus.FAILED) {
            return leaseFailure(outcome.failure())
                    ? Mono.empty()
                    : retry(work, outcome.failure()).then();
        }
        return Mono.empty();
    }

    private Mono<Void> observeQueue() {
        return leaseRunner.observeQueue(
                WorkerKind.RETENTION,
                retention::queueSnapshot
        );
    }

    private static boolean leaseFailure(Throwable error) {
        return error instanceof PushRetentionFailure failure
                && failure.failureCode().contains("LEASE_LOST");
    }

    private Mono<Integer> processClaims() {
        return processClaims(properties.batchSize());
    }

    private Mono<Integer> processClaims(int remaining) {
        if (remaining == 0) {
            return Mono.just(0);
        }
        return Mono.defer(this::processNext)
                .flatMap(processed -> processed
                        ? processClaims(remaining - 1)
                                .map(rest -> Math.addExact(1, rest))
                        : Mono.just(0));
    }

    private Mono<Boolean> retry(ClaimedWork work, Throwable error) {
        String failureCode = error instanceof PushRetentionFailure failure
                ? failure.failureCode()
                : "RETENTION_CLEANUP_FAILED";
        return retention.retry(
                work,
                failureCode,
                retryDelay(work.attemptCount()),
                clock.instant()
        );
    }

    private Duration retryDelay(int attemptCount) {
        if (attemptCount >= properties.maxAttempts()) {
            return properties.retryMaxDelay();
        }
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
