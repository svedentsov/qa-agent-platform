package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushOperationalMetricCatalog.InstrumentType;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushOperationalMetricCatalogTest {

    private static final Set<String> REQUIRED = Set.of(
            "push_evaluation_runs_total",
            "push_evaluation_upload_preflight_duration_seconds",
            "push_evaluation_upload_drafts_total",
            "push_evaluation_abandoned_uploads_total",
            "push_evaluation_rows_processed_total",
            "push_evaluation_duration_seconds",
            "push_evaluation_queue_depth",
            "push_evaluation_worker_queue_depth",
            "push_evaluation_worker_queue_age_seconds",
            "push_evaluation_worker_lease_events_total",
            "push_evaluation_findings_total",
            "push_evaluation_llm_calls_total",
            "push_evaluation_semantic_stage_attempts_total",
            "push_evaluation_semantic_candidates_total",
            "push_evaluation_semantic_budget_exhaustions_total",
            "push_evaluation_llm_cache_events_total",
            "push_evaluation_llm_cost_units_total",
            "push_evaluation_manual_reviews_total",
            "push_evaluation_batch_verdicts_total",
            "push_row_evaluations_total",
            "push_row_evaluation_duration_seconds",
            "push_row_evaluation_conflicts_total",
            "push_corrected_child_runs_total",
            "push_dashboard_queries_total",
            "push_dashboard_query_duration_seconds",
            "push_dashboard_cache_events_total",
            "push_dashboard_snapshot_stale_total"
    );

    @Test
    void catalogPinsEveryApprovedInstrumentAndBudget() {
        assertThat(PushOperationalMetricCatalog.VERSION)
                .isEqualTo("push-ops-metrics-v1");
        assertThat(PushOperationalMetricCatalog.definitions().keySet())
                .containsAll(REQUIRED)
                .contains(
                        PushOperationalMetricCatalog.SERIES_REJECTIONS_TOTAL
                )
                .doesNotContain("push_evaluation_model_calibration_status");
        assertThat(REQUIRED).hasSize(27);
        assertThat(PushOperationalMetricCatalog.GLOBAL_SERIES_BUDGET)
                .isEqualTo(2_000);
        assertThat(PushOperationalMetricCatalog.INSTRUMENT_SERIES_BUDGET)
                .isEqualTo(256);
        assertThat(PushOperationalMetricCatalog.GAUGE_FRESHNESS)
                .isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void typesUnitsBucketsAndTagsAreClosed() {
        var definitions = PushOperationalMetricCatalog.definitions().values();
        assertThat(definitions).allSatisfy(definition -> {
            assertThat(definition.seriesBudget()).isEqualTo(256);
            assertThat(definition.tagKeys()).doesNotContain(
                    "project_id",
                    "run_id",
                    "row_id",
                    "user_id",
                    "profile_id",
                    "rule_code",
                    "model"
            );
            assertThat(definition.tagValues().values())
                    .allSatisfy(values -> assertThat(values)
                            .allMatch(value ->
                                    value.matches("[A-Z][A-Z0-9_]*")));
        });
        assertThat(definitions)
                .filteredOn(definition ->
                        definition.type() == InstrumentType.COUNTER)
                .allSatisfy(definition -> {
                    assertThat(definition.name()).endsWith("_total");
                    assertThat(definition.histogramBuckets()).isEmpty();
                    assertThat(definition.freshness()).isNull();
                });
        assertThat(definitions)
                .filteredOn(definition ->
                        definition.type() == InstrumentType.TIMER)
                .allSatisfy(definition -> {
                    assertThat(definition.name())
                            .endsWith("_duration_seconds");
                    assertThat(definition.baseUnit()).isEqualTo("seconds");
                    assertThat(definition.histogramBuckets())
                            .containsExactlyElementsOf(
                                    PushOperationalMetricCatalog.TIMER_BUCKETS
                            );
                    assertThat(definition.freshness()).isNull();
                });
        assertThat(definitions)
                .filteredOn(definition ->
                        definition.type() == InstrumentType.GAUGE)
                .allSatisfy(definition -> {
                    assertThat(definition.histogramBuckets()).isEmpty();
                    assertThat(definition.freshness())
                            .isEqualTo(Duration.ofSeconds(60));
                });
    }
}
