package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .LeaseEvent;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .WorkerKind;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .AbandonedReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .BatchVerdict;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .BudgetType;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .CacheStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .CandidateOutcome;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .Currency;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .DashboardCacheStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .EvaluationStage;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .FindingSeverity;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .ManualReviewAction;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .ModelFamily;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .OperationStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RowConflictReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RowEvaluationTrigger;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RuleFamily;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .RunMetricStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .SnapshotStaleReason;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .UploadDraftStatus;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort
        .UploadPreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog;
import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog.InstrumentDefinition;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Typed recording facade for {@code push-ops-metrics-v1}. It never accepts
 * tenant or resource identifiers as metric tags.
 */
@Component
public final class PushQualityOperationalMetrics
        implements PushQualityMetricsPort, PushWorkerLeaseMetricsPort {

    private final MeterRegistry registry;
    private final Clock clock;
    private final AtomicLong queueDepth = new AtomicLong();
    private final AtomicReference<Instant> queueObservedAt =
            new AtomicReference<>();
    private final Map<CalibrationKey, CalibrationState> calibrationStates =
            new ConcurrentHashMap<>();
    private final Map<WorkerKind, WorkerQueueState> workerQueues =
            new ConcurrentHashMap<>();

    @Autowired
    public PushQualityOperationalMetrics(
            MeterRegistry registry,
            PushMetricCardinalityGuard cardinalityGuard,
            Clock clock
    ) {
        this.registry = registry;
        this.clock = Objects.requireNonNull(clock, "clock");
        cardinalityGuard.bindTo(registry);
        registerQueueGauge();
        registerWorkerQueueGauges();
    }

    private PushQualityOperationalMetrics() {
        this.registry = null;
        this.clock = Clock.systemUTC();
    }

    public static PushQualityOperationalMetrics noop() {
        return new PushQualityOperationalMetrics();
    }

    public void recordRunStatus(RunMetricStatus status) {
        increment(
                PushOperationalMetricCatalog.RUNS_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordUploadPreflight(
            Duration duration,
            UploadPreflightStatus status
    ) {
        recordTimer(
                PushOperationalMetricCatalog.UPLOAD_PREFLIGHT_DURATION,
                duration,
                "status",
                code(status)
        );
    }

    public void recordUploadDraft(UploadDraftStatus status) {
        increment(
                PushOperationalMetricCatalog.UPLOAD_DRAFTS_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordAbandonedUpload(AbandonedReason reason) {
        increment(
                PushOperationalMetricCatalog.ABANDONED_UPLOADS_TOTAL,
                1,
                "reason",
                code(reason)
        );
    }

    public void recordRowsProcessed(long rows) {
        increment(
                PushOperationalMetricCatalog.ROWS_PROCESSED_TOTAL,
                rows
        );
    }

    public void recordEvaluationDuration(
            EvaluationStage stage,
            OperationStatus status,
            Duration duration
    ) {
        recordTimer(
                PushOperationalMetricCatalog.EVALUATION_DURATION,
                duration,
                "stage",
                code(stage),
                "status",
                code(status)
        );
    }

    @Override
    public void observeQueue(
            WorkerKind worker,
            QueueSnapshot snapshot
    ) {
        if (worker == null || snapshot == null) {
            return;
        }
        workerQueues.computeIfAbsent(
                worker,
                ignored -> new WorkerQueueState()
        ).observe(snapshot);
        if (worker == WorkerKind.EVALUATION) {
            queueDepth.set(snapshot.depth());
            queueObservedAt.set(snapshot.observedAt());
        }
    }

    @Override
    public void recordLeaseEvent(
            WorkerKind worker,
            LeaseEvent event
    ) {
        increment(
                PushOperationalMetricCatalog.WORKER_LEASE_EVENTS_TOTAL,
                1,
                "worker",
                code(worker),
                "event",
                code(event)
        );
    }

    public void recordFinding(
            FindingSeverity severity,
            RuleFamily family,
            long count
    ) {
        increment(
                PushOperationalMetricCatalog.FINDINGS_TOTAL,
                count,
                "severity",
                code(severity),
                "rule_family",
                code(family)
        );
    }

    public void recordLlmCall(
            OperationStatus status,
            ModelFamily modelFamily
    ) {
        increment(
                PushOperationalMetricCatalog.LLM_CALLS_TOTAL,
                1,
                "status",
                code(status),
                "model_family",
                code(modelFamily)
        );
    }

    public void recordSemanticStageAttempt(
            SemanticTaskType taskType,
            OperationStatus status
    ) {
        increment(
                PushOperationalMetricCatalog.SEMANTIC_STAGE_ATTEMPTS_TOTAL,
                1,
                "task_type",
                code(taskType),
                "status",
                code(status)
        );
    }

    public void recordSemanticCandidate(
            SemanticTaskType taskType,
            CandidateOutcome outcome
    ) {
        increment(
                PushOperationalMetricCatalog.SEMANTIC_CANDIDATES_TOTAL,
                1,
                "task_type",
                code(taskType),
                "outcome",
                code(outcome)
        );
    }

    public void recordSemanticBudgetExhaustion(BudgetType budgetType) {
        increment(
                PushOperationalMetricCatalog
                        .SEMANTIC_BUDGET_EXHAUSTIONS_TOTAL,
                1,
                "budget_type",
                code(budgetType)
        );
    }

    public void observeCalibrationStatus(
            ModelFamily modelFamily,
            SemanticTaskType taskType,
            CalibrationStatus status
    ) {
        if (registry == null) {
            return;
        }
        CalibrationKey key = new CalibrationKey(
                modelFamily == null ? ModelFamily.UNKNOWN : modelFamily,
                taskType == null ? SemanticTaskType.UNKNOWN : taskType
        );
        CalibrationState state = calibrationStates.computeIfAbsent(
                key,
                this::registerCalibrationGauges
        );
        state.observe(
                status == null ? CalibrationStatus.UNKNOWN : status,
                clock.instant()
        );
    }

    public void recordLlmCacheEvent(CacheStatus status) {
        increment(
                PushOperationalMetricCatalog.LLM_CACHE_EVENTS_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordLlmCost(
            Currency currency,
            ModelFamily modelFamily,
            long minimalUnits
    ) {
        increment(
                PushOperationalMetricCatalog.LLM_COST_UNITS_TOTAL,
                minimalUnits,
                "currency",
                code(currency),
                "model_family",
                code(modelFamily)
        );
    }

    public void recordManualReview(ManualReviewAction action) {
        increment(
                PushOperationalMetricCatalog.MANUAL_REVIEWS_TOTAL,
                1,
                "action",
                code(action)
        );
    }

    public void recordBatchVerdict(BatchVerdict verdict) {
        increment(
                PushOperationalMetricCatalog.BATCH_VERDICTS_TOTAL,
                1,
                "verdict",
                code(verdict)
        );
    }

    public void recordRowEvaluation(
            RowEvaluationTrigger trigger,
            OperationStatus status,
            CacheStatus cacheStatus
    ) {
        increment(
                PushOperationalMetricCatalog.ROW_EVALUATIONS_TOTAL,
                1,
                "trigger",
                code(trigger),
                "status",
                code(status),
                "cache_status",
                code(cacheStatus)
        );
    }

    public void recordRowEvaluationDuration(
            RowEvaluationTrigger trigger,
            OperationStatus status,
            Duration duration
    ) {
        recordTimer(
                PushOperationalMetricCatalog.ROW_EVALUATION_DURATION,
                duration,
                "trigger",
                code(trigger),
                "status",
                code(status)
        );
    }

    public void recordRowEvaluationConflict(RowConflictReason reason) {
        increment(
                PushOperationalMetricCatalog.ROW_EVALUATION_CONFLICTS_TOTAL,
                1,
                "reason",
                code(reason)
        );
    }

    public void recordCorrectedChildRun(RunMetricStatus status) {
        increment(
                PushOperationalMetricCatalog.CORRECTED_CHILD_RUNS_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordDashboardQuery(OperationStatus status) {
        increment(
                PushOperationalMetricCatalog.DASHBOARD_QUERIES_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordDashboardQueryDuration(
            OperationStatus status,
            Duration duration
    ) {
        recordTimer(
                PushOperationalMetricCatalog.DASHBOARD_QUERY_DURATION,
                duration,
                "status",
                code(status)
        );
    }

    public void recordDashboardCacheEvent(DashboardCacheStatus status) {
        increment(
                PushOperationalMetricCatalog.DASHBOARD_CACHE_EVENTS_TOTAL,
                1,
                "status",
                code(status)
        );
    }

    public void recordDashboardSnapshotStale(SnapshotStaleReason reason) {
        increment(
                PushOperationalMetricCatalog.DASHBOARD_SNAPSHOT_STALE_TOTAL,
                1,
                "reason",
                code(reason)
        );
    }

    public static Duration elapsed(long startedNanos) {
        return Duration.ofNanos(Math.max(0, System.nanoTime() - startedNanos));
    }

    private void registerQueueGauge() {
        if (registry == null) {
            return;
        }
        InstrumentDefinition definition = PushOperationalMetricCatalog.require(
                PushOperationalMetricCatalog.QUEUE_DEPTH
        );
        Gauge.builder(
                        definition.name(),
                        this,
                        PushQualityOperationalMetrics::freshQueueDepth
                )
                .description(
                        "Eligible Push Quality evaluation jobs (unit: "
                                + definition.baseUnit()
                                + "); NaN after 60s "
                                + "without a database observation"
                )
                .register(registry);
    }

    private void registerWorkerQueueGauges() {
        if (registry == null) {
            return;
        }
        InstrumentDefinition depth = PushOperationalMetricCatalog.require(
                PushOperationalMetricCatalog.WORKER_QUEUE_DEPTH
        );
        InstrumentDefinition age = PushOperationalMetricCatalog.require(
                PushOperationalMetricCatalog.WORKER_QUEUE_AGE
        );
        for (WorkerKind worker : WorkerKind.values()) {
            WorkerQueueState state = workerQueues.computeIfAbsent(
                    worker,
                    ignored -> new WorkerQueueState()
            );
            Gauge.builder(
                            depth.name(),
                            state,
                            current -> current.depth(clock)
                    )
                    .tag("worker", worker.name())
                    .description(
                            "Fresh eligible fenced worker jobs (unit: "
                                    + depth.baseUnit() + ")"
                    )
                    .register(registry);
            Gauge.builder(
                            age.name(),
                            state,
                            current -> current.ageSeconds(clock)
                    )
                    .tag("worker", worker.name())
                    .description(
                            "Fresh oldest eligible fenced worker age (unit: "
                                    + age.baseUnit() + ")"
                    )
                    .register(registry);
        }
    }

    private CalibrationState registerCalibrationGauges(CalibrationKey key) {
        CalibrationState state = new CalibrationState();
        InstrumentDefinition definition = PushOperationalMetricCatalog.require(
                PushOperationalMetricCatalog.MODEL_CALIBRATION_STATUS
        );
        for (CalibrationStatus status : CalibrationStatus.values()) {
            Gauge.builder(
                            definition.name(),
                            state,
                            current -> current.value(status, clock)
                    )
                    .tags(
                            "model_family",
                            key.modelFamily().name(),
                            "task_type",
                            key.taskType().name(),
                            "status",
                            status.name()
                    )
                    .description(
                            "Fresh one-hot Push Quality model calibration state"
                                    + " (unit: "
                                    + definition.baseUnit()
                                    + ")"
                    )
                    .register(registry);
        }
        return state;
    }

    private double freshQueueDepth() {
        Instant observedAt = queueObservedAt.get();
        if (observedAt == null
                || observedAt.plus(
                                PushOperationalMetricCatalog.GAUGE_FRESHNESS
                        )
                        .isBefore(clock.instant())) {
            return Double.NaN;
        }
        return queueDepth.get();
    }

    private void increment(
            String name,
            long amount,
            String... tags
    ) {
        if (registry == null || amount <= 0) {
            return;
        }
        InstrumentDefinition definition =
                PushOperationalMetricCatalog.require(name);
        Counter.builder(name)
                .description("Push Quality counter (unit: "
                        + definition.baseUnit() + ")")
                .tags(Tags.of(tags))
                .register(registry)
                .increment(amount);
    }

    private void recordTimer(
            String name,
            Duration duration,
            String... tags
    ) {
        if (registry == null || duration == null || duration.isNegative()) {
            return;
        }
        InstrumentDefinition definition =
                PushOperationalMetricCatalog.require(name);
        Timer.builder(name)
                .serviceLevelObjectives(
                        definition.histogramBuckets().toArray(Duration[]::new)
                )
                .publishPercentileHistogram()
                .tags(Tags.of(tags))
                .register(registry)
                .record(duration);
    }

    private static String code(Enum<?> value) {
        return value == null
                ? "UNKNOWN"
                : value.name().toUpperCase(Locale.ROOT);
    }

    private record CalibrationKey(
            ModelFamily modelFamily,
            SemanticTaskType taskType
    ) {
    }

    private static final class CalibrationState {

        private final AtomicReference<CalibrationStatus> status =
                new AtomicReference<>(CalibrationStatus.UNKNOWN);
        private final AtomicReference<Instant> observedAt =
                new AtomicReference<>();

        void observe(CalibrationStatus value, Instant at) {
            status.set(value);
            observedAt.set(at);
        }

        double value(CalibrationStatus candidate, Clock clock) {
            Instant at = observedAt.get();
            if (at == null
                    || at.plus(PushOperationalMetricCatalog.GAUGE_FRESHNESS)
                    .isBefore(clock.instant())) {
                return Double.NaN;
            }
            return status.get() == candidate ? 1 : 0;
        }
    }

    private static final class WorkerQueueState {

        private final AtomicLong depth = new AtomicLong();
        private final AtomicLong ageMillis = new AtomicLong();
        private final AtomicReference<Instant> observedAt =
                new AtomicReference<>();

        void observe(QueueSnapshot snapshot) {
            depth.set(snapshot.depth());
            ageMillis.set(snapshot.oldestReadyAge().toMillis());
            observedAt.set(snapshot.observedAt());
        }

        double depth(Clock clock) {
            return fresh(clock) ? depth.get() : Double.NaN;
        }

        double ageSeconds(Clock clock) {
            return fresh(clock)
                    ? ageMillis.get() / 1_000.0
                    : Double.NaN;
        }

        private boolean fresh(Clock clock) {
            Instant at = observedAt.get();
            return at != null
                    && !at.plus(
                            PushOperationalMetricCatalog.GAUGE_FRESHNESS
                    ).isBefore(clock.instant());
        }
    }

}
