package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .FencedLeaseRunner.FenceStatus;
import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.LeaseEvent;
import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.WorkerKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class FencedLeaseRunnerTest {

    private final CapturingMetrics metrics = new CapturingMetrics();
    private final FencedLeaseRunner runner = new FencedLeaseRunner(metrics);

    @Test
    void longProcessorRenewsUntilItsSingleCompletion() {
        AtomicInteger renewals = new AtomicInteger();

        StepVerifier.withVirtualTime(() -> runner.run(
                        WorkerKind.EVALUATION,
                        Duration.ofSeconds(6),
                        () -> Mono.fromSupplier(() -> {
                            renewals.incrementAndGet();
                            return true;
                        }),
                        () -> Mono.delay(Duration.ofSeconds(7))
                                .thenReturn("done")
                ))
                .thenAwait(Duration.ofSeconds(7))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.COMPLETED);
                    assertThat(outcome.value()).isEqualTo("done");
                })
                .verifyComplete();

        assertThat(renewals).hasValue(3);
        assertThat(metrics.events)
                .containsOnly(LeaseEvent.RENEWED);
    }

    @Test
    void leaseLossAllowsNaturalCleanupButNeverReturnsStaleValue() {
        AtomicBoolean cleanupFinished = new AtomicBoolean();

        StepVerifier.withVirtualTime(() -> runner.run(
                        WorkerKind.EXPORT,
                        Duration.ofSeconds(6),
                        () -> Mono.just(false),
                        () -> Mono.delay(Duration.ofSeconds(3))
                                .doOnNext(ignored ->
                                        cleanupFinished.set(true))
                                .thenReturn(true)
                ))
                .thenAwait(Duration.ofSeconds(3))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.LEASE_LOST);
                    assertThat(outcome.cleanupTimedOut()).isFalse();
                })
                .verifyComplete();

        assertThat(cleanupFinished).isTrue();
        assertThat(metrics.events).contains(LeaseEvent.LOST);
    }

    @Test
    void neverEndingProcessorIsCancelledAtCleanupGrace() {
        AtomicBoolean cancelled = new AtomicBoolean();

        StepVerifier.withVirtualTime(() -> runner.run(
                        WorkerKind.EXPORT,
                        Duration.ofSeconds(6),
                        () -> Mono.just(false),
                        () -> Mono.<Boolean>never()
                                .doOnCancel(() -> cancelled.set(true))
                ))
                .thenAwait(Duration.ofSeconds(7))
                .expectNoEvent(Duration.ofMillis(999))
                .thenAwait(Duration.ofMillis(1))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.LEASE_LOST);
                    assertThat(outcome.cleanupTimedOut()).isTrue();
                })
                .verifyComplete();

        assertThat(cancelled).isTrue();
        assertThat(metrics.events).contains(
                LeaseEvent.LOST,
                LeaseEvent.CLEANUP_TIMEOUT
        );
    }

    @Test
    void renewalErrorUsesTheSameLostLeaseOutcome() {
        IllegalStateException failure = new IllegalStateException("db");

        StepVerifier.withVirtualTime(() -> runner.run(
                        WorkerKind.ROW,
                        Duration.ofSeconds(6),
                        () -> Mono.error(failure),
                        Mono::never
                ))
                .thenAwait(Duration.ofSeconds(8))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.LEASE_LOST);
                    assertThat(outcome.failure()).isSameAs(failure);
                })
                .verifyComplete();

        assertThat(metrics.events).contains(
                LeaseEvent.RENEW_ERROR,
                LeaseEvent.CLEANUP_TIMEOUT
        );
    }

    @Test
    void renewalTimeoutUsesTheSameBoundedLostLeaseOutcome() {
        AtomicBoolean processorCancelled = new AtomicBoolean();

        StepVerifier.withVirtualTime(() -> runner.run(
                        WorkerKind.RETENTION,
                        Duration.ofSeconds(6),
                        Mono::never,
                        () -> Mono.<Boolean>never()
                                .doOnCancel(() ->
                                        processorCancelled.set(true))
                ))
                .thenAwait(Duration.ofSeconds(10))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.LEASE_LOST);
                    assertThat(outcome.cleanupTimedOut()).isTrue();
                })
                .verifyComplete();

        assertThat(processorCancelled).isTrue();
        assertThat(metrics.events).containsExactly(
                LeaseEvent.RENEW_ERROR,
                LeaseEvent.CLEANUP_TIMEOUT
        );
    }

    @Test
    void synchronousProcessorSupplierFailureIsTyped() {
        IllegalStateException failure = new IllegalStateException("boom");

        StepVerifier.create(runner.run(
                        WorkerKind.PUBLICATION,
                        Duration.ofSeconds(6),
                        () -> Mono.just(true),
                        () -> {
                            throw failure;
                        }
                ))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.FAILED);
                    assertThat(outcome.failure()).isSameAs(failure);
                })
                .verifyComplete();
    }

    @Test
    void cancellationNeverLeavesAProcessorRunningOrEmitsAnOutcome() {
        AtomicBoolean started = new AtomicBoolean();
        AtomicBoolean cancelled = new AtomicBoolean();

        StepVerifier.create(runner.run(
                        WorkerKind.RETENTION,
                        Duration.ofSeconds(6),
                        () -> Mono.just(true),
                        () -> {
                            started.set(true);
                            return Mono.<Boolean>never()
                                    .doOnCancel(() -> cancelled.set(true));
                        }
                ))
                .thenCancel()
                .verify();

        assertThat(started.get() && !cancelled.get()).isFalse();
        assertThat(metrics.events).contains(LeaseEvent.CANCELLED);
    }

    @Test
    void queueObservationIsFailureIsolatedAndTyped() {
        QueueSnapshot snapshot = new QueueSnapshot(
                7,
                Duration.ofSeconds(11),
                Instant.parse("2026-08-01T12:00:00Z")
        );

        runner.observeQueue(
                WorkerKind.PUBLICATION,
                () -> Mono.just(snapshot)
        ).block();
        runner.observeQueue(
                WorkerKind.PUBLICATION,
                () -> Mono.error(new IllegalStateException("db"))
        ).block();

        assertThat(metrics.snapshots).containsExactly(snapshot);
    }

    @Test
    void timingPolicyIsSharedAndBounded() {
        assertThat(FencedLeaseRunner.heartbeatInterval(
                Duration.ofSeconds(6)
        )).isEqualTo(Duration.ofSeconds(2));
        assertThat(FencedLeaseRunner.heartbeatInterval(
                Duration.ofMinutes(5)
        )).isEqualTo(Duration.ofSeconds(30));
        assertThat(FencedLeaseRunner.cleanupGrace(
                Duration.ofSeconds(6)
        )).isEqualTo(Duration.ofSeconds(6));
        assertThat(FencedLeaseRunner.cleanupGrace(
                Duration.ofMinutes(5)
        )).isEqualTo(Duration.ofSeconds(30));
    }

    @ParameterizedTest
    @EnumSource(WorkerKind.class)
    void everyWorkerKindUsesTheSameBoundedLeaseLossContract(
            WorkerKind worker
    ) {
        AtomicBoolean cancelled = new AtomicBoolean();

        StepVerifier.withVirtualTime(() -> runner.run(
                        worker,
                        Duration.ofSeconds(6),
                        () -> Mono.just(false),
                        () -> Mono.<Boolean>never()
                                .doOnCancel(() -> cancelled.set(true))
                ))
                .thenAwait(Duration.ofSeconds(8))
                .assertNext(outcome -> {
                    assertThat(outcome.status())
                            .isEqualTo(FenceStatus.LEASE_LOST);
                    assertThat(outcome.cleanupTimedOut()).isTrue();
                })
                .verifyComplete();

        assertThat(cancelled).isTrue();
        assertThat(metrics.events).containsExactly(
                LeaseEvent.LOST,
                LeaseEvent.CLEANUP_TIMEOUT
        );
    }

    private static final class CapturingMetrics
            implements PushWorkerLeaseMetricsPort {

        private final List<LeaseEvent> events = new ArrayList<>();
        private final List<QueueSnapshot> snapshots = new ArrayList<>();

        @Override
        public void observeQueue(
                WorkerKind worker,
                QueueSnapshot snapshot
        ) {
            snapshots.add(snapshot);
        }

        @Override
        public void recordLeaseEvent(
                WorkerKind worker,
                LeaseEvent event
        ) {
            events.add(event);
        }
    }
}
