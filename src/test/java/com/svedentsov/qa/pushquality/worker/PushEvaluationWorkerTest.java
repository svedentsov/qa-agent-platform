package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageProcessor;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationWorkPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPaused;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.infrastructure.PushMetricCardinalityGuard;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluationWorkerTest {

    private static final Instant NOW = Instant.parse("2026-07-28T04:00:00Z");

    private final PushEvaluationWorkPort jobs = mock(PushEvaluationWorkPort.class);
    private final PushEvaluationStageProcessor stages = mock(PushEvaluationStageProcessor.class);
    private final PushQualityOperationalMetrics metrics =
            testMetrics();
    private final PushQualitySafeTelemetry telemetry =
            new PushQualitySafeTelemetry(ObservationRegistry.NOOP);
    private final PushEvaluationWorkerProperties properties =
            new PushEvaluationWorkerProperties(
                    true,
                    Duration.ofMinutes(2),
                    3,
                    Duration.ofSeconds(5),
                    Duration.ofMinutes(1),
                    2
            );
    private final PushEvaluationWorker worker = new PushEvaluationWorker(
            jobs,
            stages,
            properties,
            Clock.fixed(NOW, ZoneOffset.UTC),
            "worker-1",
            metrics,
            telemetry
    );

    private static PushQualityOperationalMetrics testMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard = new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        return new PushQualityOperationalMetrics(
                registry,
                guard,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void claimsProcessesAndAdvancesExactlyOneStage() {
        ClaimedJob job = job(1);
        StageOutcome outcome = StageOutcome.progressed(2, 3, 0, 0, "CSV_VALIDATED");
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.just(outcome));
        when(jobs.advance(job, outcome, RunStatus.EVALUATING, NOW))
                .thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).advance(job, outcome, RunStatus.EVALUATING, NOW);
        verify(jobs, never()).retry(any(), any(), any());
    }

    @Test
    void cooperativePauseParksTheClaimWithoutRetryOrFailure() {
        ClaimedJob job = job(RunStatus.EVALUATING, 1);
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.error(
                new PushEvaluationPaused()
        ));
        when(jobs.pause(job)).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).pause(job);
        verify(jobs, never()).retry(any(), any(), any());
        verify(jobs, never()).fail(any(), any(), any());
        verify(jobs, never()).advance(any(), any(), any(), any());
    }

    @Test
    void heartbeatKeepsStageAliveBeyondOriginalLeaseUntilCompletion() {
        PushEvaluationWorkerProperties shortLease = new PushEvaluationWorkerProperties(
                true,
                Duration.ofSeconds(6),
                3,
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                2
        );
        PushEvaluationWorker heartbeatWorker = new PushEvaluationWorker(
                jobs,
                stages,
                shortLease,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-1",
                metrics,
                telemetry
        );
        ClaimedJob job = job(1);
        StageOutcome outcome = StageOutcome.progressed(2, 3, 0, 0, "CSV_VALIDATED");
        AtomicBoolean finalAdvanceStarted = new AtomicBoolean();
        when(jobs.claimNext("worker-1", NOW, Duration.ofSeconds(6)))
                .thenReturn(Mono.just(job));
        when(jobs.renewLease(job, NOW, Duration.ofSeconds(6)))
                .thenAnswer(ignored -> {
                    assertThat(finalAdvanceStarted).isFalse();
                    return Mono.just(true);
                });
        when(stages.process(job)).thenReturn(Mono.defer(() ->
                Mono.delay(Duration.ofSeconds(7)).thenReturn(outcome)
        ));
        when(jobs.advance(job, outcome, RunStatus.EVALUATING, NOW))
                .thenAnswer(ignored -> {
                    finalAdvanceStarted.set(true);
                    return Mono.just(true);
                });

        StepVerifier.withVirtualTime(heartbeatWorker::processNext)
                .thenAwait(Duration.ofSeconds(7))
                .expectNext(true)
                .verifyComplete();

        verify(jobs, atLeast(3)).renewLease(
                job,
                NOW,
                Duration.ofSeconds(6)
        );
        verify(jobs).advance(job, outcome, RunStatus.EVALUATING, NOW);
        assertThat(finalAdvanceStarted).isTrue();
    }

    @Test
    void renewalLossCancelsNeverEndingStageAndReleasesPollingSlot() {
        PushEvaluationWorkerProperties shortLease = new PushEvaluationWorkerProperties(
                true,
                Duration.ofSeconds(6),
                3,
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                1
        );
        PushEvaluationWorker heartbeatWorker = new PushEvaluationWorker(
                jobs,
                stages,
                shortLease,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-1",
                metrics,
                telemetry
        );
        ClaimedJob job = job(1);
        ClaimedJob next = job(1);
        StageOutcome nextOutcome = StageOutcome.progressed(
                1,
                1,
                0,
                0,
                "CSV_VALIDATED"
        );
        AtomicBoolean stageCancelled = new AtomicBoolean();
        when(jobs.claimNext("worker-1", NOW, Duration.ofSeconds(6)))
                .thenReturn(Mono.just(job), Mono.just(next));
        when(jobs.renewLease(job, NOW, Duration.ofSeconds(6)))
                .thenReturn(Mono.just(false));
        when(stages.process(job)).thenReturn(Mono.<StageOutcome>never()
                .doOnCancel(() -> stageCancelled.set(true)));
        when(stages.process(next)).thenReturn(Mono.just(nextOutcome));
        when(jobs.advance(
                next,
                nextOutcome,
                RunStatus.EVALUATING,
                NOW
        )).thenReturn(Mono.just(true));

        StepVerifier.withVirtualTime(heartbeatWorker::poll)
                .thenAwait(Duration.ofSeconds(7))
                .then(() -> {
                    verify(jobs, never()).retry(any(), any(), any());
                    verify(jobs, never()).advance(any(), any(), any(), any());
                })
                .thenAwait(Duration.ofSeconds(1))
                .verifyComplete();

        assertThat(stageCancelled).isTrue();
        StepVerifier.create(heartbeatWorker.poll()).verifyComplete();
        verify(jobs).advance(
                next,
                nextOutcome,
                RunStatus.EVALUATING,
                NOW
        );
        verify(jobs, never()).retry(any(), any(), any());
        verify(jobs, never()).fail(any(), any(), any());
    }

    @Test
    void renewalLossWaitsForPhysicalStageCleanupWithinBound() {
        PushEvaluationWorkerProperties shortLease = new PushEvaluationWorkerProperties(
                true,
                Duration.ofSeconds(6),
                3,
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                2
        );
        PushEvaluationWorker heartbeatWorker = new PushEvaluationWorker(
                jobs,
                stages,
                shortLease,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-1",
                metrics,
                telemetry
        );
        ClaimedJob job = job(1);
        StageOutcome outcome = StageOutcome.progressed(2, 3, 0, 0, "CSV_VALIDATED");
        Sinks.One<StageOutcome> processingFinished = Sinks.one();
        Sinks.One<Void> cleanupFinished = Sinks.one();
        AtomicBoolean cleanupStarted = new AtomicBoolean();
        when(jobs.claimNext("worker-1", NOW, Duration.ofSeconds(6)))
                .thenReturn(Mono.just(job));
        when(jobs.renewLease(job, NOW, Duration.ofSeconds(6)))
                .thenReturn(Mono.just(false));
        when(stages.process(job)).thenReturn(processingFinished.asMono()
                .flatMap(stageOutcome -> Mono.defer(() -> {
                    cleanupStarted.set(true);
                    return cleanupFinished.asMono().thenReturn(stageOutcome);
                })));

        StepVerifier.withVirtualTime(heartbeatWorker::processNext)
                .thenAwait(Duration.ofSeconds(2))
                .then(() -> assertThat(processingFinished.tryEmitValue(outcome))
                        .isEqualTo(Sinks.EmitResult.OK))
                .then(() -> {
                    assertThat(cleanupStarted).isTrue();
                    verify(jobs, never()).retry(any(), any(), any());
                    verify(jobs, never()).advance(any(), any(), any(), any());
                })
                .then(() -> assertThat(cleanupFinished.tryEmitEmpty())
                        .isEqualTo(Sinks.EmitResult.OK))
                .expectNext(false)
                .verifyComplete();

        verify(jobs, never()).retry(any(), any(), any());
        verify(jobs, never()).advance(any(), any(), any(), any());
    }

    @Test
    void heartbeatIntervalIsOneThirdOfLeaseAndCappedAtThirtySeconds() {
        assertThat(PushEvaluationWorker.heartbeatInterval(Duration.ofSeconds(6)))
                .isEqualTo(Duration.ofSeconds(2));
        assertThat(PushEvaluationWorker.heartbeatInterval(Duration.ofMinutes(5)))
                .isEqualTo(Duration.ofSeconds(30));
        assertThat(PushEvaluationWorker.cleanupGrace(Duration.ofSeconds(6)))
                .isEqualTo(Duration.ofSeconds(6));
        assertThat(PushEvaluationWorker.cleanupGrace(Duration.ofMinutes(5)))
                .isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void schedulesBoundedRetryWithoutPersistingExceptionText() {
        ClaimedJob job = job(1);
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.just(job));
        when(stages.process(job))
                .thenReturn(Mono.error(new StageFailure("CSV_READ_TRANSIENT", true)));
        when(jobs.retry(
                job,
                "CSV_READ_TRANSIENT",
                Duration.ofSeconds(5)
        )).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).retry(
                job,
                "CSV_READ_TRANSIENT",
                Duration.ofSeconds(5)
        );
        verify(jobs, never()).fail(any(), any(), any());
    }

    @Test
    void firstAggregatingFailureUsesFreshPerStageRetryBudget() {
        ClaimedJob job = job(RunStatus.AGGREGATING, 1);
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.error(
                new StageFailure("AGGREGATION_TRANSIENT", true)
        ));
        when(jobs.retry(
                job,
                "AGGREGATION_TRANSIENT",
                Duration.ofSeconds(5)
        )).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).retry(
                job,
                "AGGREGATION_TRANSIENT",
                Duration.ofSeconds(5)
        );
        verify(jobs, never()).fail(any(), any(), any());
    }

    @Test
    void terminallyFailsNonRetryableOrExhaustedWork() {
        ClaimedJob job = job(3);
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.error(new RuntimeException("secret raw text")));
        when(jobs.fail(job, "STAGE_EXECUTION_FAILED", NOW)).thenReturn(Mono.just(true));

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        verify(jobs).fail(job, "STAGE_EXECUTION_FAILED", NOW);
        verify(jobs, never()).retry(any(), eq("secret raw text"), any());
    }

    @Test
    void emptyQueueIsAStableNoOp() {
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenReturn(Mono.empty());

        StepVerifier.create(worker.processNext())
                .expectNext(false)
                .verifyComplete();

        verify(stages, never()).process(any());
    }

    @Test
    void slowStageDoesNotStarveAnotherQueuedRun() {
        ClaimedJob slowJob = job(1);
        ClaimedJob shortJob = job(1);
        ClaimedJob nextStageJob = job(1);
        StageOutcome outcome = StageOutcome.progressed(
                1,
                1,
                0,
                0,
                "CSV_VALIDATED"
        );
        AtomicInteger claims = new AtomicInteger();
        Sinks.One<StageOutcome> slowCompletion = Sinks.one();
        Sinks.One<Boolean> shortAdvanced = Sinks.one();
        Sinks.One<Boolean> nextStageAdvanced = Sinks.one();
        when(jobs.claimNext("worker-1", NOW, Duration.ofMinutes(2)))
                .thenAnswer(ignored -> switch (claims.getAndIncrement()) {
                    case 0 -> Mono.just(slowJob);
                    case 1 -> Mono.just(shortJob);
                    case 2 -> Mono.just(nextStageJob);
                    default -> Mono.empty();
                });
        when(stages.process(slowJob))
                .thenReturn(slowCompletion.asMono());
        when(stages.process(shortJob)).thenReturn(Mono.just(outcome));
        when(stages.process(nextStageJob)).thenReturn(Mono.just(outcome));
        when(jobs.advance(shortJob, outcome, RunStatus.EVALUATING, NOW))
                .thenAnswer(ignored -> {
                    shortAdvanced.tryEmitValue(true);
                    return Mono.just(true);
                });
        when(jobs.advance(nextStageJob, outcome, RunStatus.EVALUATING, NOW))
                .thenAnswer(ignored -> {
                    nextStageAdvanced.tryEmitValue(true);
                    return Mono.just(true);
                });

        var subscription = worker.poll().subscribe();
        try {
            assertThat(shortAdvanced.asMono().block(Duration.ofSeconds(2)))
                    .isTrue();
            worker.poll().block(Duration.ofSeconds(2));
            assertThat(nextStageAdvanced.asMono().block(Duration.ofSeconds(2)))
                    .isTrue();
            verify(stages).process(slowJob);
            verify(stages).process(shortJob);
            verify(stages).process(nextStageJob);
        } finally {
            subscription.dispose();
        }
    }

    private ClaimedJob job(int attempt) {
        return job(RunStatus.VALIDATING, attempt);
    }

    private ClaimedJob job(RunStatus status, int attempt) {
        return new ClaimedJob(
                UUID.randomUUID(),
                UUID.randomUUID(),
                status,
                0,
                attempt,
                "worker-1",
                UUID.randomUUID(),
                NOW.plusSeconds(120)
        );
    }
}
