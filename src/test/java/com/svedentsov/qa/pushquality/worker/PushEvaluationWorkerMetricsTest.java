package com.svedentsov.qa.pushquality.worker;

import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationStageProcessor;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationWorkPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.infrastructure.PushMetricCardinalityGuard;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluationWorkerMetricsTest {

    private static final Instant NOW =
            Instant.parse("2026-07-28T10:00:00Z");

    @Test
    void committedTerminalStagePublishesActualRunVerdictAndDurations() {
        PushEvaluationWorkPort jobs = mock(PushEvaluationWorkPort.class);
        PushEvaluationStageProcessor stages = mock(PushEvaluationStageProcessor.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(
                        registry,
                        guard,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        PushEvaluationWorkerProperties properties =
                new PushEvaluationWorkerProperties(
                        true,
                        Duration.ofMinutes(2),
                        3,
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(1),
                        2
                );
        ClaimedJob job = new ClaimedJob(
                UUID.randomUUID(),
                UUID.randomUUID(),
                RunStatus.AGGREGATING,
                10,
                1,
                "worker-metrics",
                UUID.randomUUID(),
                NOW.plusSeconds(120),
                3,
                NOW.minusSeconds(90)
        );
        StageOutcome outcome = new StageOutcome(
                10,
                10,
                10,
                0,
                95.0,
                "PASS",
                "BATCH_AGGREGATED",
                Map.of()
        );
        when(jobs.queueSnapshot()).thenReturn(
                Mono.just(new QueueSnapshot(1L, Duration.ZERO, NOW)),
                Mono.just(new QueueSnapshot(0L, Duration.ZERO, NOW))
        );
        when(jobs.claimNext(
                "worker-metrics",
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.just(outcome));
        when(jobs.advance(job, outcome, RunStatus.COMPLETED, NOW))
                .thenReturn(Mono.just(true));
        PushEvaluationWorker worker = new PushEvaluationWorker(
                jobs,
                stages,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-metrics",
                metrics,
                new PushQualitySafeTelemetry(ObservationRegistry.NOOP)
        );

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        assertThat(registry.get(
                        PushOperationalMetricCatalog.RUNS_TOTAL
                )
                .tag("status", "COMPLETED")
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.BATCH_VERDICTS_TOTAL
                )
                .tag("verdict", "PASS")
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.EVALUATION_DURATION
                )
                .tags("stage", "AGGREGATING", "status", "SUCCESS")
                .timer()
                .count()).isEqualTo(1);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.EVALUATION_DURATION
                )
                .tags("stage", "OVERALL", "status", "SUCCESS")
                .timer()
                .totalTime(java.util.concurrent.TimeUnit.SECONDS))
                .isEqualTo(90);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.QUEUE_DEPTH
                )
                .gauge()
                .value()).isZero();
        assertThat(registry.getMeters())
                .flatExtracting(meter -> meter.getId().getTags())
                .noneMatch(tag -> tag.getValue().equals(
                        job.projectId().toString()
                ) || tag.getValue().equals(job.runId().toString()));
    }

    @Test
    void committedEvaluationStageCountsLogicalRowsAndPersistedFindings() {
        PushEvaluationWorkPort jobs = mock(PushEvaluationWorkPort.class);
        PushEvaluationStageProcessor stages = mock(PushEvaluationStageProcessor.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(
                        registry,
                        guard,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );
        PushEvaluationWorkerProperties properties =
                new PushEvaluationWorkerProperties(
                        true,
                        Duration.ofMinutes(2),
                        3,
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(1),
                        2
                );
        ClaimedJob job = new ClaimedJob(
                UUID.randomUUID(),
                UUID.randomUUID(),
                RunStatus.EVALUATING,
                2,
                1,
                "worker-metrics",
                UUID.randomUUID(),
                NOW.plusSeconds(120),
                3,
                NOW.minusSeconds(90)
        );
        StageOutcome outcome = new StageOutcome(
                5,
                5,
                5,
                0,
                null,
                null,
                "DETERMINISTIC_EVALUATION_COMPLETED",
                Map.of("findingCounts", Map.of(
                        "HIGH|PRIVACY", 2L,
                        "CRITICAL|DUPLICATE", 1L
                ))
        );
        when(jobs.queueSnapshot()).thenReturn(
                Mono.just(new QueueSnapshot(1L, Duration.ZERO, NOW)),
                Mono.just(new QueueSnapshot(0L, Duration.ZERO, NOW))
        );
        when(jobs.claimNext(
                "worker-metrics",
                NOW,
                Duration.ofMinutes(2)
        )).thenReturn(Mono.just(job));
        when(stages.process(job)).thenReturn(Mono.just(outcome));
        when(jobs.advance(job, outcome, RunStatus.AGGREGATING, NOW))
                .thenReturn(Mono.just(true));
        PushEvaluationWorker worker = new PushEvaluationWorker(
                jobs,
                stages,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC),
                "worker-metrics",
                metrics,
                new PushQualitySafeTelemetry(ObservationRegistry.NOOP)
        );

        StepVerifier.create(worker.processNext())
                .expectNext(true)
                .verifyComplete();

        assertThat(registry.get(
                        PushOperationalMetricCatalog.ROWS_PROCESSED_TOTAL
                )
                .counter()
                .count()).isEqualTo(5);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.FINDINGS_TOTAL
                )
                .tags("severity", "HIGH", "rule_family", "PRIVACY")
                .counter()
                .count()).isEqualTo(2);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.FINDINGS_TOTAL
                )
                .tags(
                        "severity", "CRITICAL",
                        "rule_family", "DUPLICATE"
                )
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.find(
                        PushOperationalMetricCatalog.RUNS_TOTAL
                )
                .meters()).isEmpty();
    }
}
