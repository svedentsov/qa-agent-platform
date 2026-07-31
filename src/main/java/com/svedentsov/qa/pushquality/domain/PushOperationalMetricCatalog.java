package com.svedentsov.qa.pushquality.domain;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Versioned, tenant-free operational instrument contract for Push Quality.
 */
public final class PushOperationalMetricCatalog {

    public static final String VERSION = "push-ops-metrics-v1";
    public static final int GLOBAL_SERIES_BUDGET = 2_000;
    public static final int INSTRUMENT_SERIES_BUDGET = 256;
    public static final Duration GAUGE_FRESHNESS = Duration.ofSeconds(60);
    public static final List<Duration> TIMER_BUCKETS = List.of(
            Duration.ofMillis(100),
            Duration.ofMillis(250),
            Duration.ofMillis(500),
            Duration.ofSeconds(1),
            Duration.ofMillis(2_500),
            Duration.ofSeconds(5),
            Duration.ofSeconds(10),
            Duration.ofSeconds(30),
            Duration.ofSeconds(60),
            Duration.ofSeconds(300),
            Duration.ofSeconds(900),
            Duration.ofSeconds(1_800),
            Duration.ofSeconds(7_200)
    );

    public static final String RUNS_TOTAL = "push_evaluation_runs_total";
    public static final String UPLOAD_PREFLIGHT_DURATION =
            "push_evaluation_upload_preflight_duration_seconds";
    public static final String UPLOAD_DRAFTS_TOTAL =
            "push_evaluation_upload_drafts_total";
    public static final String ABANDONED_UPLOADS_TOTAL =
            "push_evaluation_abandoned_uploads_total";
    public static final String ROWS_PROCESSED_TOTAL =
            "push_evaluation_rows_processed_total";
    public static final String EVALUATION_DURATION =
            "push_evaluation_duration_seconds";
    public static final String QUEUE_DEPTH = "push_evaluation_queue_depth";
    public static final String WORKER_QUEUE_DEPTH =
            "push_evaluation_worker_queue_depth";
    public static final String WORKER_QUEUE_AGE =
            "push_evaluation_worker_queue_age_seconds";
    public static final String WORKER_LEASE_EVENTS_TOTAL =
            "push_evaluation_worker_lease_events_total";
    public static final String FINDINGS_TOTAL =
            "push_evaluation_findings_total";
    public static final String LLM_CALLS_TOTAL =
            "push_evaluation_llm_calls_total";
    public static final String SEMANTIC_STAGE_ATTEMPTS_TOTAL =
            "push_evaluation_semantic_stage_attempts_total";
    public static final String SEMANTIC_CANDIDATES_TOTAL =
            "push_evaluation_semantic_candidates_total";
    public static final String SEMANTIC_BUDGET_EXHAUSTIONS_TOTAL =
            "push_evaluation_semantic_budget_exhaustions_total";
    public static final String MODEL_CALIBRATION_STATUS =
            "push_evaluation_model_calibration_status";
    public static final String LLM_CACHE_EVENTS_TOTAL =
            "push_evaluation_llm_cache_events_total";
    public static final String LLM_COST_UNITS_TOTAL =
            "push_evaluation_llm_cost_units_total";
    public static final String MANUAL_REVIEWS_TOTAL =
            "push_evaluation_manual_reviews_total";
    public static final String BATCH_VERDICTS_TOTAL =
            "push_evaluation_batch_verdicts_total";
    public static final String ROW_EVALUATIONS_TOTAL =
            "push_row_evaluations_total";
    public static final String ROW_EVALUATION_DURATION =
            "push_row_evaluation_duration_seconds";
    public static final String ROW_EVALUATION_CONFLICTS_TOTAL =
            "push_row_evaluation_conflicts_total";
    public static final String CORRECTED_CHILD_RUNS_TOTAL =
            "push_corrected_child_runs_total";
    public static final String DASHBOARD_QUERIES_TOTAL =
            "push_dashboard_queries_total";
    public static final String DASHBOARD_QUERY_DURATION =
            "push_dashboard_query_duration_seconds";
    public static final String DASHBOARD_CACHE_EVENTS_TOTAL =
            "push_dashboard_cache_events_total";
    public static final String DASHBOARD_SNAPSHOT_STALE_TOTAL =
            "push_dashboard_snapshot_stale_total";
    public static final String SERIES_REJECTIONS_TOTAL =
            "push_evaluation_metric_series_rejections_total";

    private static final Set<String> RUN_STATUS = values(
            "UPLOADED", "STARTED", "COMPLETED", "FAILED", "CANCELLED",
            "UNKNOWN"
    );
    private static final Set<String> OPERATION_STATUS = values(
            "SUCCESS", "FAILURE", "RETRY", "CANCELLED", "EXPIRED",
            "ABSTAIN", "INVALID", "UNAVAILABLE", "UNKNOWN"
    );
    private static final Set<String> SEMANTIC_TASK = values(
            "CLAIM_EXTRACT", "LANGUAGE_RELATION_EVALUATE",
            "TONE_SAFETY_CLASSIFY", "FINDING_VERIFY", "REMEDIATION_PLAN",
            "OTHER", "UNKNOWN"
    );
    private static final Set<String> MODEL_FAMILY = values(
            "GPT_OSS_20B", "OTHER", "UNKNOWN"
    );
    private static final Set<String> WORKER_KIND = values(
            "EVALUATION", "ROW", "EXPORT", "RETENTION", "PUBLICATION"
    );
    private static final Set<String> LEASE_EVENT = values(
            "RENEWED", "LOST", "RENEW_ERROR", "CLEANUP_TIMEOUT",
            "CANCELLED"
    );

    private static final Map<String, InstrumentDefinition> DEFINITIONS =
            buildDefinitions();

    private PushOperationalMetricCatalog() {
    }

    public static Map<String, InstrumentDefinition> definitions() {
        return DEFINITIONS;
    }

    public static InstrumentDefinition require(String name) {
        InstrumentDefinition definition = DEFINITIONS.get(name);
        if (definition == null) {
            throw new IllegalArgumentException(
                    "Unknown Push Quality operational instrument"
            );
        }
        return definition;
    }

    public static boolean isPushOperationalName(String name) {
        return name != null
                && (name.startsWith("push_evaluation_")
                || name.startsWith("push_row_")
                || name.startsWith("push_dashboard_")
                || name.startsWith("push_corrected_"));
    }

    private static Map<String, InstrumentDefinition> buildDefinitions() {
        Map<String, InstrumentDefinition> result = new LinkedHashMap<>();
        add(result, counter(RUNS_TOTAL, "runs", tags("status", RUN_STATUS)));
        add(result, timer(
                UPLOAD_PREFLIGHT_DURATION,
                tags("status", values(
                        "SUCCESS", "CONTRACT_FAILURE", "STORAGE_FAILURE",
                        "PERSISTENCE_FAILURE", "AUTHORIZATION_FAILURE",
                        "UNKNOWN"
                ))
        ));
        add(result, counter(
                UPLOAD_DRAFTS_TOTAL,
                "drafts",
                tags("status", values(
                        "UPLOADED", "PREFLIGHT_FAILED", "STORE_FAILED",
                        "PERSIST_FAILED", "AUTHORIZATION_FAILED", "UNKNOWN"
                ))
        ));
        add(result, counter(
                ABANDONED_UPLOADS_TOTAL,
                "drafts",
                tags("reason", values(
                        "DRAFT_EXPIRED", "USER_CANCELLED", "UNKNOWN"
                ))
        ));
        add(result, counter(ROWS_PROCESSED_TOTAL, "rows", Map.of()));
        add(result, timer(
                EVALUATION_DURATION,
                tags(
                        "stage", values(
                                "VALIDATING", "EVALUATING", "AGGREGATING",
                                "OVERALL", "UNKNOWN"
                        ),
                        "status", OPERATION_STATUS
                )
        ));
        add(result, gauge(
                QUEUE_DEPTH,
                "runs",
                Map.of(),
                GAUGE_FRESHNESS
        ));
        add(result, gauge(
                WORKER_QUEUE_DEPTH,
                "jobs",
                tags("worker", WORKER_KIND),
                GAUGE_FRESHNESS
        ));
        add(result, gauge(
                WORKER_QUEUE_AGE,
                "seconds",
                tags("worker", WORKER_KIND),
                GAUGE_FRESHNESS
        ));
        add(result, counter(
                WORKER_LEASE_EVENTS_TOTAL,
                "events",
                tags(
                        "worker", WORKER_KIND,
                        "event", LEASE_EVENT
                )
        ));
        add(result, counter(
                FINDINGS_TOTAL,
                "findings",
                tags(
                        "severity", values(
                                "CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO",
                                "UNKNOWN"
                        ),
                        "rule_family", values(
                                "CONTRACT", "PLACEHOLDER", "UNICODE",
                                "PROVIDER_LIMIT", "RECIPIENT_ID", "PRIVACY",
                                "DUPLICATE", "SEMANTIC", "OTHER", "UNKNOWN"
                        )
                )
        ));
        add(result, counter(
                LLM_CALLS_TOTAL,
                "calls",
                tags("status", OPERATION_STATUS, "model_family", MODEL_FAMILY)
        ));
        add(result, counter(
                SEMANTIC_STAGE_ATTEMPTS_TOTAL,
                "attempts",
                tags("task_type", SEMANTIC_TASK, "status", OPERATION_STATUS)
        ));
        add(result, counter(
                SEMANTIC_CANDIDATES_TOTAL,
                "candidates",
                tags(
                        "task_type", SEMANTIC_TASK,
                        "outcome", values(
                                "ACCEPTED", "REJECTED", "ABSTAINED", "INVALID",
                                "UNKNOWN"
                        )
                )
        ));
        add(result, counter(
                SEMANTIC_BUDGET_EXHAUSTIONS_TOTAL,
                "exhaustions",
                tags("budget_type", values(
                        "ROW_CALLS", "ROW_TOKENS", "RUN_CALLS", "RUN_TOKENS",
                        "QUEUE_CONCURRENCY", "VERIFIER_CALLS",
                        "REMEDIATION_CALLS", "WALL_TIME", "CIRCUIT_OPEN",
                        "OTHER", "UNKNOWN"
                ))
        ));
        add(result, gauge(
                MODEL_CALIBRATION_STATUS,
                "status",
                tags(
                        "model_family", MODEL_FAMILY,
                        "task_type", SEMANTIC_TASK,
                        "status", values(
                                "UNCALIBRATED", "CALIBRATED", "DEGRADED",
                                "UNKNOWN"
                        )
                ),
                GAUGE_FRESHNESS
        ));
        add(result, counter(
                LLM_CACHE_EVENTS_TOTAL,
                "events",
                tags("status", values(
                        "MISS", "REUSED", "BYPASSED", "REJECTED", "UNKNOWN"
                ))
        ));
        add(result, counter(
                LLM_COST_UNITS_TOTAL,
                "currency_minimal_units",
                tags(
                        "currency", values(
                                "USD_CENTS", "RUB_KOPECKS", "OTHER", "UNKNOWN"
                        ),
                        "model_family", MODEL_FAMILY
                )
        ));
        add(result, counter(
                MANUAL_REVIEWS_TOTAL,
                "reviews",
                tags("action", values(
                        "ACCEPT_FINDING", "DISMISS_FINDING", "APPROVE_ROW",
                        "BLOCK_ROW", "UNKNOWN"
                ))
        ));
        add(result, counter(
                BATCH_VERDICTS_TOTAL,
                "verdicts",
                tags("verdict", values(
                        "PASS", "WARN", "REVIEW", "BLOCK", "UNKNOWN"
                ))
        ));
        add(result, counter(
                ROW_EVALUATIONS_TOTAL,
                "evaluations",
                tags(
                        "trigger", values(
                                "INITIAL_BATCH", "EDITED_CONTENT", "RESCORE",
                                "UNKNOWN"
                        ),
                        "status", OPERATION_STATUS,
                        "cache_status", values(
                                "MISS", "REUSED", "BYPASSED", "UNKNOWN"
                        )
                )
        ));
        add(result, timer(
                ROW_EVALUATION_DURATION,
                tags(
                        "trigger", values(
                                "INITIAL_BATCH", "EDITED_CONTENT", "RESCORE",
                                "UNKNOWN"
                        ),
                        "status", OPERATION_STATUS
                )
        ));
        add(result, counter(
                ROW_EVALUATION_CONFLICTS_TOTAL,
                "conflicts",
                tags("reason", values(
                        "ACTIVE_EVALUATION", "VERSION_MISMATCH",
                        "IDEMPOTENCY_CONFLICT", "SOURCE_EXPIRED", "OTHER",
                        "UNKNOWN"
                ))
        ));
        add(result, counter(
                CORRECTED_CHILD_RUNS_TOTAL,
                "runs",
                tags("status", RUN_STATUS)
        ));
        add(result, counter(
                DASHBOARD_QUERIES_TOTAL,
                "queries",
                tags("status", OPERATION_STATUS)
        ));
        add(result, timer(
                DASHBOARD_QUERY_DURATION,
                tags("status", OPERATION_STATUS)
        ));
        add(result, counter(
                DASHBOARD_CACHE_EVENTS_TOTAL,
                "events",
                tags("status", values(
                        "MISS", "HIT", "BYPASSED", "EXPIRED", "UNKNOWN"
                ))
        ));
        add(result, counter(
                DASHBOARD_SNAPSHOT_STALE_TOTAL,
                "snapshots",
                tags("reason", values(
                        "DECISION_VERSION_CHANGED", "DATA_CUTOFF_CHANGED",
                        "EXPIRED", "INCOMPATIBLE", "OTHER", "UNKNOWN"
                ))
        ));
        add(result, counter(
                SERIES_REJECTIONS_TOTAL,
                "rejections",
                tags("reason", values(
                        "UNKNOWN_INSTRUMENT", "UNKNOWN_TAG", "INSTRUMENT_TYPE",
                        "TAG_VALUE_MAPPED",
                        "INSTRUMENT_BUDGET", "GLOBAL_BUDGET", "UNKNOWN"
                ))
        ));
        return Map.copyOf(result);
    }

    private static InstrumentDefinition counter(
            String name,
            String baseUnit,
            Map<String, Set<String>> tags
    ) {
        return new InstrumentDefinition(
                name,
                InstrumentType.COUNTER,
                baseUnit,
                tags,
                List.of(),
                null,
                INSTRUMENT_SERIES_BUDGET
        );
    }

    private static InstrumentDefinition timer(
            String name,
            Map<String, Set<String>> tags
    ) {
        return new InstrumentDefinition(
                name,
                InstrumentType.TIMER,
                "seconds",
                tags,
                TIMER_BUCKETS,
                null,
                INSTRUMENT_SERIES_BUDGET
        );
    }

    private static InstrumentDefinition gauge(
            String name,
            String baseUnit,
            Map<String, Set<String>> tags,
            Duration freshness
    ) {
        return new InstrumentDefinition(
                name,
                InstrumentType.GAUGE,
                baseUnit,
                tags,
                List.of(),
                freshness,
                INSTRUMENT_SERIES_BUDGET
        );
    }

    private static void add(
            Map<String, InstrumentDefinition> target,
            InstrumentDefinition definition
    ) {
        if (target.putIfAbsent(definition.name(), definition) != null) {
            throw new IllegalStateException(
                    "Duplicate Push Quality operational instrument"
            );
        }
    }

    private static Map<String, Set<String>> tags(
            String firstKey,
            Set<String> firstValues,
            Object... remaining
    ) {
        Map<String, Set<String>> result = new LinkedHashMap<>();
        result.put(firstKey, firstValues);
        if (remaining.length % 2 != 0) {
            throw new IllegalArgumentException("Tag pairs are required");
        }
        for (int index = 0; index < remaining.length; index += 2) {
            result.put(
                    Objects.toString(remaining[index]),
                    castValues(remaining[index + 1])
            );
        }
        return Map.copyOf(result);
    }

    @SuppressWarnings("unchecked")
    private static Set<String> castValues(Object values) {
        return (Set<String>) values;
    }

    private static Set<String> values(String... values) {
        return Set.of(values);
    }

    public enum InstrumentType {
        COUNTER,
        TIMER,
        GAUGE
    }

    public record InstrumentDefinition(
            String name,
            InstrumentType type,
            String baseUnit,
            Map<String, Set<String>> tagValues,
            List<Duration> histogramBuckets,
            Duration freshness,
            int seriesBudget
    ) {

        public InstrumentDefinition {
            name = required(name, "name");
            Objects.requireNonNull(type, "type");
            baseUnit = required(baseUnit, "baseUnit");
            tagValues = Map.copyOf(tagValues == null ? Map.of() : tagValues);
            histogramBuckets = List.copyOf(
                    histogramBuckets == null ? List.of() : histogramBuckets
            );
            if (seriesBudget < 1) {
                throw new IllegalArgumentException(
                        "seriesBudget must be positive"
                );
            }
            if (type == InstrumentType.TIMER
                    && histogramBuckets.isEmpty()) {
                throw new IllegalArgumentException(
                        "Timer histogram buckets are required"
                );
            }
            if (type == InstrumentType.GAUGE
                    && (freshness == null
                    || freshness.isZero()
                    || freshness.isNegative())) {
                throw new IllegalArgumentException(
                        "Gauge freshness is required"
                );
            }
        }

        public Set<String> tagKeys() {
            return tagValues.keySet();
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }
}
