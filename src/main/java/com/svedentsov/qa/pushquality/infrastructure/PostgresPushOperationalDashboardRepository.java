package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushOperationalDashboardPort;
import com.svedentsov.qa.pushquality.application
        .PushOperationalDashboardPort.OperationalDashboardSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.GroupKey;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.MetricStatus;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.OperationalObservation;
import com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.PointKind;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain
        .PushOperationalDashboardContracts.READ_MODEL_VERSION;

/**
 * Reads the versioned operational dashboard projection in one SQL statement.
 * Every branch therefore shares one PostgreSQL MVCC snapshot and DB as-of.
 */
@Repository
public class PostgresPushOperationalDashboardRepository
        implements PushOperationalDashboardPort {

    static final int ROUND_TRIPS_PER_SNAPSHOT = 1;

    private static final String SNAPSHOT_QUERY = """
            SELECT read_model_version,
                   as_of,
                   branch,
                   payload::TEXT AS payload_json
              FROM push_operational_dashboard_snapshot_v2(
                  :projectId,
                  :from,
                  :to
              )
            """;

    private static final Set<String> SINGLETON_BRANCHES = Set.of(
            "RUN_SUMMARY",
            "QUEUE_SUMMARY",
            "SEMANTIC_SUMMARY",
            "CACHE_SUMMARY",
            "REVIEW_SUMMARY",
            "CORRECTED_SUMMARY",
            "DASHBOARD_HEALTH_SUMMARY"
    );
    private static final Pattern SAFE_CATEGORY =
            Pattern.compile("^[A-Z0-9][A-Z0-9_./:+-]{0,79}$");

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushOperationalDashboardRepository(
            DatabaseClient database,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<OperationalDashboardSnapshot> load(
            UUID projectId,
            Instant from,
            Instant to
    ) {
        return database.sql(SNAPSHOT_QUERY)
                .bind("projectId", projectId)
                .bind("from", timestamp(from))
                .bind("to", timestamp(to))
                .map((row, metadata) -> part(row))
                .all()
                .collectList()
                .map(this::snapshot);
    }

    private SnapshotPart part(Row row) {
        String version = requiredText(row, "read_model_version");
        String branch = requiredText(row, "branch");
        String payload = requiredText(row, "payload_json");
        try {
            return new SnapshotPart(
                    version,
                    requiredInstant(row, "as_of"),
                    branch,
                    new JsonValues(objectMapper.readTree(payload))
            );
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                    "Operational dashboard projection returned invalid JSON",
                    error
            );
        }
    }

    private OperationalDashboardSnapshot snapshot(
            List<SnapshotPart> parts
    ) {
        if (parts.isEmpty()) {
            throw new IllegalStateException(
                    "Operational dashboard projection returned no branches"
            );
        }
        SnapshotPart identity = parts.get(0);
        if (!READ_MODEL_VERSION.equals(identity.readModelVersion())) {
            throw new IllegalStateException(
                    "Operational dashboard read model is unsupported"
            );
        }
        Map<String, Integer> counts = new HashMap<>();
        List<OperationalObservation> observations = new ArrayList<>();
        for (SnapshotPart part : parts) {
            if (!identity.readModelVersion().equals(
                    part.readModelVersion()
            ) || !identity.asOf().equals(part.asOf())) {
                throw new IllegalStateException(
                        "Operational dashboard branches have mixed identity"
                );
            }
            counts.merge(part.branch(), 1, Integer::sum);
            observations.addAll(map(part.branch(), part.values()));
        }
        for (String branch : SINGLETON_BRANCHES) {
            if (counts.getOrDefault(branch, 0) != 1) {
                throw new IllegalStateException(
                        "Operational dashboard branch is incomplete: "
                                + branch
                );
            }
        }
        addMissingDashboardHealthBreakdowns(observations);
        return new OperationalDashboardSnapshot(
                identity.readModelVersion(),
                identity.asOf(),
                observations
        );
    }

    private static List<OperationalObservation> map(
            String branch,
            JsonValues row
    ) {
        return switch (branch) {
            case "RUN_SUMMARY" -> runSummary(row);
            case "DAILY_RUNS" -> dailyRuns(row);
            case "FAILURE_REASON" -> List.of(failureReason(row));
            case "QUEUE_SUMMARY" -> queueSummary(row);
            case "SEMANTIC_SUMMARY" -> semanticSummary(row);
            case "DAILY_SEMANTIC" -> dailySemantic(row);
            case "CACHE_SUMMARY" -> cacheSummary(row);
            case "DAILY_CACHE" -> List.of(dailyCache(row));
            case "REVIEW_SUMMARY" -> reviewSummary(row);
            case "REVIEW_BREAKDOWN" -> List.of(reviewBreakdown(row));
            case "CORRECTED_SUMMARY" -> correctedSummary(row);
            case "DASHBOARD_HEALTH_SUMMARY" -> dashboardHealth(row);
            case "DASHBOARD_HEALTH_BREAKDOWN" ->
                    List.of(dashboardHealthBreakdown(row));
            default -> throw new IllegalStateException(
                    "Unknown operational dashboard branch: " + branch
            );
        };
    }

    private static List<OperationalObservation> runSummary(JsonValues row) {
        List<OperationalObservation> result = new ArrayList<>();
        long runs = row.requiredLong("runs_total");
        long failed = row.requiredLong("failed_runs");
        long terminal = row.requiredLong("terminal_runs");
        result.add(kpi(
                GroupKey.THROUGHPUT,
                "runs_total",
                "Runs за период",
                "runs",
                runs
        ));
        result.add(kpi(
                GroupKey.THROUGHPUT,
                "rows_processed_total",
                "Обработано строк",
                "rows",
                row.requiredLong("rows_processed")
        ));
        result.add(kpi(
                GroupKey.THROUGHPUT,
                "completed_runs_total",
                "Завершённые runs",
                "runs",
                row.requiredLong("completed_runs")
        ));
        result.add(kpi(
                GroupKey.FAILURES,
                "failed_runs_total",
                "Неуспешные runs",
                "runs",
                failed
        ));
        result.add(kpi(
                GroupKey.FAILURES,
                "cancelled_runs_total",
                "Отменённые runs",
                "runs",
                row.requiredLong("cancelled_runs")
        ));
        result.add(rate(
                GroupKey.FAILURES,
                "terminal_run_failure_rate",
                "Failure rate terminal runs",
                failed,
                terminal,
                "NO_TERMINAL_RUNS"
        ));
        result.add(kpi(
                GroupKey.UPLOAD_PREFLIGHT,
                "abandoned_drafts_total",
                "Отменённые незапущенные drafts",
                "drafts",
                row.requiredLong("abandoned_drafts")
        ));
        addPercentiles(
                result,
                GroupKey.LATENCY,
                "run_duration",
                "Run duration",
                row,
                "run"
        );
        addPercentiles(
                result,
                GroupKey.UPLOAD_PREFLIGHT,
                "preflight_duration",
                "Upload/preflight duration",
                row,
                "preflight"
        );
        return result;
    }

    private static List<OperationalObservation> dailyRuns(JsonValues row) {
        Instant bucket = row.requiredInstant("bucket_start");
        return List.of(
                timeSeries(
                        GroupKey.THROUGHPUT,
                        "runs_per_day",
                        "Runs per day",
                        "runs",
                        row.requiredLong("runs_started"),
                        bucket
                ),
                timeSeries(
                        GroupKey.THROUGHPUT,
                        "rows_processed_per_day",
                        "Rows processed per day",
                        "rows",
                        row.requiredLong("rows_processed"),
                        bucket
                ),
                timeSeries(
                        GroupKey.FAILURES,
                        "failed_runs_per_day",
                        "Failed runs per day",
                        "runs",
                        row.requiredLong("failed_runs"),
                        bucket
                ),
                timeSeries(
                        GroupKey.REVIEW_BLOCK,
                        "blocked_runs_per_day",
                        "Blocked runs per day",
                        "runs",
                        row.requiredLong("blocked_runs"),
                        bucket
                ),
                timeSeries(
                        GroupKey.CORRECTED_RUNS,
                        "corrected_runs_per_day",
                        "Corrected runs per day",
                        "runs",
                        row.requiredLong("corrected_runs"),
                        bucket
                )
        );
    }

    private static OperationalObservation failureReason(JsonValues row) {
        return category(
                GroupKey.FAILURES,
                "failure_reason_distribution",
                "Failure reasons",
                "failures",
                row.requiredLong("occurrences"),
                safeCategory(row.text("category"))
        );
    }

    private static List<OperationalObservation> queueSummary(JsonValues row) {
        long activeRuns = row.requiredLong("active_runs");
        long rowJobs = row.requiredLong("row_jobs");
        long publications = row.requiredLong("publication_jobs");
        return List.of(
                kpi(
                        GroupKey.QUEUE,
                        "queue_depth",
                        "Текущая глубина очереди",
                        "jobs",
                        activeRuns + rowJobs + publications
                ),
                kpi(
                        GroupKey.QUEUE,
                        "active_run_jobs",
                        "Активные batch jobs",
                        "jobs",
                        activeRuns
                ),
                kpi(
                        GroupKey.QUEUE,
                        "active_row_jobs",
                        "Активные row jobs",
                        "jobs",
                        rowJobs
                ),
                kpi(
                        GroupKey.QUEUE,
                        "pending_publications",
                        "AgentOps publications",
                        "jobs",
                        publications
                ),
                notAvailable(
                        GroupKey.QUEUE,
                        "queue_depth_history",
                        "История глубины очереди",
                        PointKind.KPI,
                        "jobs",
                        null,
                        "QUEUE_HISTORY_NOT_PERSISTED"
                )
        );
    }

    private static List<OperationalObservation> semanticSummary(
            JsonValues row
    ) {
        List<OperationalObservation> result = new ArrayList<>();
        long calls = row.requiredLong("calls");
        result.add(kpi(
                GroupKey.LLM,
                "llm_calls_total",
                "LLM calls",
                "calls",
                calls
        ));
        result.add(kpi(
                GroupKey.LLM,
                "llm_input_tokens_total",
                "Input tokens",
                "tokens",
                row.requiredLong("input_tokens")
        ));
        result.add(kpi(
                GroupKey.LLM,
                "llm_output_tokens_total",
                "Output tokens",
                "tokens",
                row.requiredLong("output_tokens")
        ));
        result.add(rate(
                GroupKey.LLM,
                "llm_failure_rate",
                "LLM failure rate",
                row.requiredLong("failed_calls"),
                calls,
                "NO_LLM_CALLS"
        ));
        addPercentiles(
                result,
                GroupKey.LLM,
                "llm_call_latency",
                "LLM call latency",
                row,
                "latency"
        );
        result.add(notAvailable(
                GroupKey.LLM,
                "llm_cost_units_total",
                "LLM cost",
                PointKind.KPI,
                "currency_minimal_units",
                null,
                "LOCAL_MODEL_COST_NOT_CONFIGURED"
        ));
        return result;
    }

    private static List<OperationalObservation> dailySemantic(
            JsonValues row
    ) {
        Instant bucket = row.requiredInstant("bucket_start");
        return List.of(
                timeSeries(
                        GroupKey.LLM,
                        "llm_calls_per_day",
                        "LLM calls per day",
                        "calls",
                        row.requiredLong("calls"),
                        bucket
                ),
                timeSeries(
                        GroupKey.LLM,
                        "llm_tokens_per_day",
                        "LLM tokens per day",
                        "tokens",
                        row.requiredLong("tokens"),
                        bucket
                )
        );
    }

    private static List<OperationalObservation> cacheSummary(JsonValues row) {
        long total = row.requiredLong("evaluations");
        long reused = row.requiredLong("reused");
        return List.of(
                rate(
                        GroupKey.CACHE,
                        "semantic_cache_hit_rate",
                        "Cache hit rate",
                        reused,
                        total,
                        "NO_ROW_EVALUATIONS"
                ),
                category(
                        GroupKey.CACHE,
                        "semantic_cache_status_distribution",
                        "Cache status",
                        "events",
                        row.requiredLong("miss"),
                        "MISS"
                ),
                category(
                        GroupKey.CACHE,
                        "semantic_cache_status_distribution",
                        "Cache status",
                        "events",
                        reused,
                        "REUSED"
                ),
                category(
                        GroupKey.CACHE,
                        "semantic_cache_status_distribution",
                        "Cache status",
                        "events",
                        row.requiredLong("bypassed"),
                        "BYPASSED"
                )
        );
    }

    private static OperationalObservation dailyCache(JsonValues row) {
        String status = safeCategory(row.text("cache_status"));
        return timeSeries(
                GroupKey.CACHE,
                "cache_" + status.toLowerCase(Locale.ROOT) + "_per_day",
                "Cache " + status + " per day",
                "events",
                row.requiredLong("events"),
                row.requiredInstant("bucket_start")
        );
    }

    private static List<OperationalObservation> reviewSummary(JsonValues row) {
        List<OperationalObservation> result = new ArrayList<>();
        long reviews = row.requiredLong("reviews_total");
        long evaluations = row.requiredLong("row_evaluations");
        result.add(kpi(
                GroupKey.REVIEW_BLOCK,
                "manual_reviews_total",
                "Manual reviews",
                "reviews",
                reviews
        ));
        result.add(rate(
                GroupKey.REVIEW_BLOCK,
                "manual_review_block_rate",
                "Manual-review block rate",
                row.requiredLong("block_reviews"),
                reviews,
                "NO_MANUAL_REVIEWS"
        ));
        result.add(kpi(
                GroupKey.ROW_REEVALUATION,
                "row_evaluations_total",
                "Row evaluations",
                "evaluations",
                evaluations
        ));
        result.add(kpi(
                GroupKey.ROW_REEVALUATION,
                "individual_reevaluations_total",
                "Individual re-evaluations",
                "evaluations",
                row.requiredLong("individual_evaluations")
        ));
        result.add(rate(
                GroupKey.ROW_REEVALUATION,
                "row_evaluation_failure_rate",
                "Row-evaluation failure rate",
                row.requiredLong("failed_evaluations"),
                evaluations,
                "NO_ROW_EVALUATIONS"
        ));
        addPercentiles(
                result,
                GroupKey.LATENCY,
                "row_evaluation_duration",
                "Row-evaluation duration",
                row,
                "row_latency"
        );
        result.add(notAvailable(
                GroupKey.ROW_REEVALUATION,
                "row_evaluation_conflicts_total",
                "Re-evaluation conflicts",
                PointKind.KPI,
                "conflicts",
                null,
                "PROJECT_CONFLICT_EVENTS_NOT_PERSISTED"
        ));
        return result;
    }

    private static OperationalObservation reviewBreakdown(JsonValues row) {
        return category(
                GroupKey.REVIEW_BLOCK,
                "manual_review_action_distribution",
                "Manual review actions",
                "reviews",
                row.requiredLong("occurrences"),
                safeCategory(row.text("category"))
        );
    }

    private static List<OperationalObservation> correctedSummary(
            JsonValues row
    ) {
        List<OperationalObservation> result = new ArrayList<>();
        result.add(kpi(
                GroupKey.CORRECTED_RUNS,
                "corrected_runs_total",
                "Corrected child runs",
                "runs",
                row.requiredLong("runs")
        ));
        result.add(category(
                GroupKey.CORRECTED_RUNS,
                "corrected_run_status_distribution",
                "Corrected run status",
                "runs",
                row.requiredLong("completed"),
                "COMPLETED"
        ));
        result.add(category(
                GroupKey.CORRECTED_RUNS,
                "corrected_run_status_distribution",
                "Corrected run status",
                "runs",
                row.requiredLong("failed"),
                "FAILED"
        ));
        addPercentiles(
                result,
                GroupKey.CORRECTED_RUNS,
                "corrected_run_duration",
                "Corrected run duration",
                row,
                "corrected"
        );
        return result;
    }

    private static List<OperationalObservation> dashboardHealth(
            JsonValues row
    ) {
        List<OperationalObservation> result = new ArrayList<>();
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_snapshots_total",
                "Созданные snapshots",
                "snapshots",
                row.requiredLong("snapshots")
        ));
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "expired_dashboard_snapshots_total",
                "Истёкшие snapshots",
                "snapshots",
                row.requiredLong("expired")
        ));
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_filter_combinations",
                "Filter combinations",
                "combinations",
                row.requiredLong("filter_combinations")
        ));
        long total = row.requiredLong("query_total");
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_queries_total",
                "Dashboard queries",
                "queries",
                total
        ));
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_query_failures_total",
                "Dashboard query failures",
                "queries",
                row.requiredLong("query_failure")
        ));
        result.add(kpi(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_query_unavailable_total",
                "Dashboard query unavailable",
                "queries",
                row.requiredLong("query_unavailable")
        ));
        result.add(rate(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_query_success_rate",
                "Dashboard query success rate",
                row.requiredLong("query_success"),
                total,
                "NO_PROJECT_QUERY_SAMPLES"
        ));
        addPercentiles(
                result,
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_query_latency",
                "Dashboard query latency",
                row,
                "query"
        );
        result.add(rate(
                GroupKey.DASHBOARD_HEALTH,
                "dashboard_cache_hit_rate",
                "Dashboard cache hit rate",
                row.requiredLong("cache_hits"),
                row.requiredLong("cache_total"),
                "NO_PROJECT_CACHE_SAMPLES"
        ));
        return result;
    }

    private static OperationalObservation dashboardHealthBreakdown(
            JsonValues row
    ) {
        boolean cache = "DASHBOARD_CACHE".equals(row.text("kind"));
        return category(
                GroupKey.DASHBOARD_HEALTH,
                cache
                        ? "dashboard_cache_status_distribution"
                        : "dashboard_stale_reason_distribution",
                cache
                        ? "Dashboard cache status"
                        : "Snapshot stale reasons",
                "events",
                row.requiredLong("event_count"),
                safeCategory(row.text("category"))
        );
    }

    private static void addMissingDashboardHealthBreakdowns(
            List<OperationalObservation> observations
    ) {
        boolean hasCache = observations.stream().anyMatch(value ->
                value.metricKey().equals(
                        "dashboard_cache_status_distribution"
                ));
        boolean hasStale = observations.stream().anyMatch(value ->
                value.metricKey().equals(
                        "dashboard_stale_reason_distribution"
                ));
        if (!hasCache) {
            observations.add(notAvailable(
                    GroupKey.DASHBOARD_HEALTH,
                    "dashboard_cache_status_distribution",
                    "Dashboard cache status",
                    PointKind.CATEGORY,
                    "events",
                    "UNKNOWN",
                    "NO_PROJECT_CACHE_SAMPLES"
            ));
        }
        if (!hasStale) {
            observations.add(notAvailable(
                    GroupKey.DASHBOARD_HEALTH,
                    "dashboard_stale_reason_distribution",
                    "Snapshot stale reasons",
                    PointKind.CATEGORY,
                    "events",
                    "UNKNOWN",
                    "NO_PROJECT_STALE_SAMPLES"
            ));
        }
    }

    private static OperationalObservation kpi(
            GroupKey group,
            String key,
            String label,
            String unit,
            long value
    ) {
        return available(
                group,
                key,
                label,
                PointKind.KPI,
                unit,
                BigDecimal.valueOf(value),
                null,
                null,
                null,
                null
        );
    }

    private static OperationalObservation rate(
            GroupKey group,
            String key,
            String label,
            long numerator,
            long denominator,
            String emptyReason
    ) {
        if (denominator == 0) {
            return notAvailable(
                    group,
                    key,
                    label,
                    PointKind.KPI,
                    "ratio",
                    null,
                    emptyReason
            );
        }
        return available(
                group,
                key,
                label,
                PointKind.KPI,
                "ratio",
                BigDecimal.valueOf(numerator).divide(
                        BigDecimal.valueOf(denominator),
                        9,
                        RoundingMode.HALF_UP
                ),
                numerator,
                denominator,
                null,
                null
        );
    }

    private static OperationalObservation category(
            GroupKey group,
            String key,
            String label,
            String unit,
            long value,
            String category
    ) {
        return available(
                group,
                key,
                label,
                PointKind.CATEGORY,
                unit,
                BigDecimal.valueOf(value),
                null,
                null,
                null,
                category
        );
    }

    private static OperationalObservation timeSeries(
            GroupKey group,
            String key,
            String label,
            String unit,
            long value,
            Instant bucket
    ) {
        return available(
                group,
                key,
                label,
                PointKind.TIME_SERIES,
                unit,
                BigDecimal.valueOf(value),
                null,
                null,
                bucket,
                null
        );
    }

    private static OperationalObservation available(
            GroupKey group,
            String key,
            String label,
            PointKind kind,
            String unit,
            BigDecimal value,
            Long numerator,
            Long denominator,
            Instant bucket,
            String category
    ) {
        return new OperationalObservation(
                group,
                key,
                label,
                kind,
                MetricStatus.AVAILABLE,
                unit,
                value,
                numerator,
                denominator,
                bucket,
                category,
                null
        );
    }

    private static OperationalObservation notAvailable(
            GroupKey group,
            String key,
            String label,
            PointKind kind,
            String unit,
            String category,
            String reason
    ) {
        return new OperationalObservation(
                group,
                key,
                label,
                kind,
                MetricStatus.NOT_AVAILABLE,
                unit,
                null,
                null,
                null,
                null,
                category,
                reason
        );
    }

    private static void addPercentiles(
            List<OperationalObservation> target,
            GroupKey group,
            String key,
            String label,
            JsonValues row,
            String prefix
    ) {
        addPercentile(target, group, key, label, row, prefix + "_p50", "P50");
        addPercentile(target, group, key, label, row, prefix + "_p95", "P95");
        addPercentile(target, group, key, label, row, prefix + "_p99", "P99");
    }

    private static void addPercentile(
            List<OperationalObservation> target,
            GroupKey group,
            String key,
            String label,
            JsonValues row,
            String column,
            String percentile
    ) {
        BigDecimal value = row.decimal(column);
        if (value == null) {
            target.add(notAvailable(
                    group,
                    key,
                    label,
                    PointKind.PERCENTILE,
                    "seconds",
                    percentile,
                    "NO_COMPLETED_SAMPLES"
            ));
            return;
        }
        target.add(available(
                group,
                key,
                label,
                PointKind.PERCENTILE,
                "seconds",
                value,
                null,
                null,
                null,
                percentile
        ));
    }

    private static String safeCategory(String value) {
        if (value == null) {
            return "UNKNOWN";
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        return SAFE_CATEGORY.matcher(normalized).matches()
                ? normalized
                : "OTHER";
    }

    private static String requiredText(Row row, String column) {
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant requiredInstant(Row row, String column) {
        OffsetDateTime offset = row.get(column, OffsetDateTime.class);
        if (offset != null) {
            return offset.toInstant();
        }
        Instant instant = row.get(column, Instant.class);
        if (instant != null) {
            return instant;
        }
        throw new IllegalStateException(column + " is required");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record SnapshotPart(
            String readModelVersion,
            Instant asOf,
            String branch,
            JsonValues values
    ) {
    }

    private record JsonValues(JsonNode node) {

        private JsonValues {
            if (node == null || !node.isObject()) {
                throw new IllegalArgumentException(
                        "Operational dashboard payload must be an object"
                );
            }
        }

        long requiredLong(String field) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull() || !value.isNumber()) {
                throw new IllegalStateException(field + " is required");
            }
            return value.longValue();
        }

        BigDecimal decimal(String field) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull()) {
                return null;
            }
            if (!value.isNumber() && !value.isTextual()) {
                throw new IllegalStateException(field + " is invalid");
            }
            return new BigDecimal(value.asText());
        }

        String text(String field) {
            JsonNode value = node.get(field);
            return value == null || value.isNull() ? null : value.asText();
        }

        Instant requiredInstant(String field) {
            String value = text(field);
            if (value == null || value.isBlank()) {
                throw new IllegalStateException(field + " is required");
            }
            return OffsetDateTime.parse(value).toInstant();
        }
    }
}
