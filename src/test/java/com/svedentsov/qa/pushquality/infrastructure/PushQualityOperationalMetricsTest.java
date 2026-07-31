package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .BatchVerdict;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .EvaluationStage;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .ModelFamily;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .OperationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .LeaseEvent;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class PushQualityOperationalMetricsTest {

    @Test
    void recordsCountersHistogramsAndFreshQueueGauge() {
        MutableClock clock = new MutableClock(
                Instant.parse("2026-07-28T10:00:00Z")
        );
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(registry, guard, clock);

        metrics.recordRunStatus(RunMetricStatus.COMPLETED);
        metrics.recordBatchVerdict(BatchVerdict.WARN);
        metrics.recordRowsProcessed(42);
        metrics.recordEvaluationDuration(
                EvaluationStage.OVERALL,
                OperationStatus.SUCCESS,
                Duration.ofSeconds(3)
        );
        metrics.observeQueue(
                WorkerKind.EVALUATION,
                new QueueSnapshot(7, Duration.ZERO, clock.instant())
        );

        assertThat(registry.get(
                        PushOperationalMetricCatalog.RUNS_TOTAL
                )
                .tag("status", "COMPLETED")
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.BATCH_VERDICTS_TOTAL
                )
                .tag("verdict", "WARN")
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.ROWS_PROCESSED_TOTAL
                )
                .counter()
                .count()).isEqualTo(42);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.EVALUATION_DURATION
                )
                .tags("stage", "OVERALL", "status", "SUCCESS")
                .timer()
                .totalTime(java.util.concurrent.TimeUnit.SECONDS))
                .isEqualTo(3);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.QUEUE_DEPTH
                )
                .gauge()
                .value()).isEqualTo(7);

        clock.advance(Duration.ofSeconds(61));

        assertThat(registry.get(
                        PushOperationalMetricCatalog.QUEUE_DEPTH
                )
                .gauge()
                .value()).isNaN();
        assertThat(registry.getMeters())
                .flatExtracting(meter -> meter.getId().getTags())
                .noneMatch(tag -> tag.getKey().matches(
                        "project_id|run_id|row_id|user_id|profile_id"
                ));
    }

    @Test
    void calibrationGaugeIsFreshOneHotAndThenBecomesUnknownByStaleness() {
        MutableClock clock = new MutableClock(
                Instant.parse("2026-07-28T10:00:00Z")
        );
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(registry, guard, clock);

        metrics.observeCalibrationStatus(
                ModelFamily.GPT_OSS_20B,
                SemanticTaskType.CLAIM_EXTRACT,
                CalibrationStatus.CALIBRATED
        );

        assertThat(calibration(registry, "CALIBRATED")).isEqualTo(1);
        assertThat(calibration(registry, "UNCALIBRATED")).isZero();

        clock.advance(Duration.ofSeconds(61));

        assertThat(calibration(registry, "CALIBRATED")).isNaN();
        assertThat(calibration(registry, "UNCALIBRATED")).isNaN();
    }

    @Test
    void workerQueueAndLeaseSignalsHaveOnlyClosedTaxonomySeries() {
        MutableClock clock = new MutableClock(
                Instant.parse("2026-08-01T13:00:00Z")
        );
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(registry, guard, clock);

        metrics.observeQueue(
                WorkerKind.EXPORT,
                new QueueSnapshot(
                        7,
                        Duration.ofSeconds(11),
                        clock.instant()
                )
        );
        metrics.recordLeaseEvent(WorkerKind.EXPORT, LeaseEvent.LOST);

        assertThat(registry.get(
                        PushOperationalMetricCatalog.WORKER_QUEUE_DEPTH
                )
                .tag("worker", "EXPORT")
                .gauge()
                .value()).isEqualTo(7);
        assertThat(registry.get(
                        PushOperationalMetricCatalog.WORKER_QUEUE_AGE
                )
                .tag("worker", "EXPORT")
                .gauge()
                .value()).isEqualTo(11);
        assertThat(registry.get(
                        PushOperationalMetricCatalog
                                .WORKER_LEASE_EVENTS_TOTAL
                )
                .tags("worker", "EXPORT", "event", "LOST")
                .counter()
                .count()).isEqualTo(1);
        assertThat(registry.find(
                        PushOperationalMetricCatalog.WORKER_QUEUE_DEPTH
                ).gauges()).hasSize(WorkerKind.values().length);
        assertThat(registry.find(
                        PushOperationalMetricCatalog.WORKER_QUEUE_AGE
                ).gauges()).hasSize(WorkerKind.values().length);

        clock.advance(Duration.ofSeconds(61));

        assertThat(registry.get(
                        PushOperationalMetricCatalog.WORKER_QUEUE_DEPTH
                )
                .tag("worker", "EXPORT")
                .gauge()
                .value()).isNaN();
        assertThat(registry.get(
                        PushOperationalMetricCatalog.WORKER_QUEUE_AGE
                )
                .tag("worker", "EXPORT")
                .gauge()
                .value()).isNaN();
    }

    @Test
    void prometheusPublishesApprovedNamesWithoutDuplicatedUnits() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(
                PrometheusConfig.DEFAULT
        );
        PushMetricCardinalityGuard guard =
                new PushMetricCardinalityGuard();
        registry.config().meterFilter(guard);
        PushQualityOperationalMetrics metrics =
                new PushQualityOperationalMetrics(
                        registry,
                        guard,
                        Clock.fixed(
                                Instant.parse("2026-07-28T10:00:00Z"),
                                ZoneOffset.UTC
                        )
                );

        metrics.recordRunStatus(RunMetricStatus.COMPLETED);
        metrics.recordEvaluationDuration(
                EvaluationStage.EVALUATING,
                OperationStatus.SUCCESS,
                Duration.ofSeconds(2)
        );
        metrics.observeQueue(
                WorkerKind.EVALUATION,
                new QueueSnapshot(
                        4,
                        Duration.ZERO,
                        Instant.parse("2026-07-28T10:00:00Z")
                )
        );
        String scrape = registry.scrape();

        assertThat(scrape)
                .contains(
                        "push_evaluation_runs_total",
                        "push_evaluation_duration_seconds_bucket",
                        "push_evaluation_duration_seconds_count",
                        "push_evaluation_duration_seconds_sum",
                        "push_evaluation_queue_depth"
                )
                .containsPattern(
                        "(?m)^push_evaluation_runs_total\\{"
                                + "status=\"COMPLETED\"} 1\\.0$"
                )
                .containsPattern(
                        "(?m)^push_evaluation_queue_depth 4\\.0$"
                )
                .doesNotContain(
                        "push_evaluation_runs_total_total",
                        "push_evaluation_runs_total_runs",
                        "push_evaluation_duration_seconds_seconds",
                        "project_id",
                        "run_id",
                        "row_id",
                        "user_id"
                );
    }

    private static double calibration(
            SimpleMeterRegistry registry,
            String status
    ) {
        return registry.get(
                        PushOperationalMetricCatalog.MODEL_CALIBRATION_STATUS
                )
                .tags(
                        "model_family", "GPT_OSS_20B",
                        "task_type", "CLAIM_EXTRACT",
                        "status", status
                )
                .gauge()
                .value();
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
