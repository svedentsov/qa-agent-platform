package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushMetricContracts.FilterFacet;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricDefinition;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricDirection;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricGrain;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricValueType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PrivacyClass;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.DESCRIPTION_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.FINDING_SEVERITY_TAXONOMY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.ISSUE_CODE_TAXONOMY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.PROVIDER_MARGIN_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.QUANTILE_METHOD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.ROW_VERDICT_TAXONOMY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.SCORE_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.TITLE_BUCKET_SET_VERSION;

/**
 * Versioned strict union of every approved product-quality metric.
 */
@Component
public final class PushMetricDefinitionRegistry {

    private static final Set<FilterFacet> ALL_FILTERS =
            Set.of(FilterFacet.values());
    private static final String AGGREGATION_VERSION =
            "push-product-aggregation-v1";
    private static final String FILTERED_ROWS = "FILTERED_ROWS";
    private static final String FILTERED_FINDINGS = "FILTERED_FINDINGS";
    private static final String FILTERED_CLUSTERS = "FILTERED_CLUSTERS";

    private final Map<String, MetricDefinition> definitions;

    public PushMetricDefinitionRegistry() {
        Map<String, MetricDefinition> values = new LinkedHashMap<>();
        add(values, scalar(
                "batch_system_verdict",
                MetricGrain.RUN,
                "VERDICT",
                MetricDirection.NEUTRAL,
                "KPI"
        ));
        add(values, scalar(
                "batch_effective_verdict",
                MetricGrain.RUN,
                "VERDICT",
                MetricDirection.NEUTRAL,
                "KPI"
        ));
        add(values, scalar(
                "batch_quality_score",
                MetricGrain.ROW,
                "SCORE",
                MetricDirection.HIGHER_IS_BETTER,
                "KPI"
        ));
        add(values, scalar(
                "total_rows",
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.NEUTRAL,
                "KPI"
        ));
        add(values, scalar(
                "ready_rows",
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.HIGHER_IS_BETTER,
                "KPI"
        ));
        add(values, scalar(
                "review_rows",
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.LOWER_IS_BETTER,
                "KPI"
        ));
        add(values, scalar(
                "blocked_rows",
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.LOWER_IS_BETTER,
                "KPI"
        ));
        add(values, categories(
                "row_verdict_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                ROW_VERDICT_TAXONOMY_VERSION
        ));
        add(values, categories(
                "finding_severity_distribution",
                MetricGrain.FINDING,
                "FINDINGS",
                FILTERED_FINDINGS,
                FINDING_SEVERITY_TAXONOMY_VERSION
        ));
        add(values, quantiles("soft_score_quantiles"));
        add(values, histogram(
                "soft_score_histogram",
                MetricGrain.ROW,
                "SCORE",
                FILTERED_ROWS,
                SCORE_BUCKET_SET_VERSION
        ));
        add(values, categories(
                "quality_dimension_summary",
                MetricGrain.ROW,
                "SCORE",
                FILTERED_ROWS,
                "quality-dimension-v1"
        ));
        add(values, categories(
                "issue_code_distribution",
                MetricGrain.FINDING,
                "FINDINGS",
                FILTERED_FINDINGS,
                ISSUE_CODE_TAXONOMY_VERSION
        ));
        add(values, categories(
                "claim_type_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "claim-type-v1"
        ));
        add(values, categories(
                "detected_language_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "bcp47-language-v1"
        ));
        add(values, categories(
                "cta_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "cta-v1"
        ));
        add(values, categories(
                "topic_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "topic-v1"
        ));
        add(values, categories(
                "discount_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "discount-v1"
        ));
        add(values, categories(
                "tone_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "tone-v1"
        ));
        add(values, histogram(
                "title_grapheme_histogram",
                MetricGrain.ROW,
                "GRAPHEMES",
                FILTERED_ROWS,
                TITLE_BUCKET_SET_VERSION
        ));
        add(values, histogram(
                "description_grapheme_histogram",
                MetricGrain.ROW,
                "GRAPHEMES",
                FILTERED_ROWS,
                DESCRIPTION_BUCKET_SET_VERSION
        ));
        add(values, histogram(
                "provider_limit_margin_histogram",
                MetricGrain.ROW,
                "GRAPHEMES",
                FILTERED_ROWS,
                PROVIDER_MARGIN_BUCKET_SET_VERSION
        ));
        add(values, rate(
                "exact_duplicate_rate",
                MetricGrain.ROW,
                "RATIO",
                FILTERED_ROWS,
                MetricDirection.LOWER_IS_BETTER
        ));
        add(values, rate(
                "near_duplicate_rate",
                MetricGrain.ROW,
                "RATIO",
                FILTERED_ROWS,
                MetricDirection.LOWER_IS_BETTER
        ));
        add(values, scalar(
                "effective_variant_count",
                MetricGrain.ROW,
                "VARIANTS",
                MetricDirection.NEUTRAL,
                "KPI"
        ));
        add(values, rate(
                "top_cluster_share",
                MetricGrain.CLUSTER,
                "RATIO",
                FILTERED_ROWS,
                MetricDirection.LOWER_IS_BETTER
        ));
        add(values, histogram(
                "semantic_cluster_size_distribution",
                MetricGrain.CLUSTER,
                "ROWS",
                FILTERED_CLUSTERS,
                "semantic-cluster-size-buckets-v1"
        ));
        add(values, categories(
                "not_evaluated_dimension_distribution",
                MetricGrain.ROW,
                "ROWS",
                FILTERED_ROWS,
                "dimension-na-reason-v1"
        ));
        add(values, categories(
                "hard_gate_rule_distribution",
                MetricGrain.FINDING,
                "FINDINGS",
                FILTERED_FINDINGS,
                "hard-gate-rule-v1"
        ));
        add(values, new MetricDefinition(
                "outlier_rows",
                METRIC_DEFINITION_VERSION,
                MetricValueType.TABLE_REFERENCE,
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.NEUTRAL,
                FILTERED_ROWS,
                AGGREGATION_VERSION,
                null,
                null,
                null,
                ALL_FILTERS,
                PrivacyClass.PROJECT_ROW_REFERENCE,
                "TABLE"
        ));
        definitions = java.util.Collections.unmodifiableMap(
                new LinkedHashMap<>(values)
        );
        if (definitions.size() != 30) {
            throw new IllegalStateException(
                    "Push product metric catalog must contain 30 metrics"
            );
        }
    }

    public List<MetricDefinition> definitions() {
        return definitions.values().stream().toList();
    }

    public MetricDefinition require(String metricKey) {
        MetricDefinition definition = definitions.get(metricKey);
        if (definition == null) {
            throw new IllegalArgumentException(
                    "UNKNOWN_METRIC_KEY:" + metricKey
            );
        }
        return definition;
    }

    /**
     * Unknown persisted metrics remain inspectable as a privacy-safe table.
     */
    public MetricDefinition definitionOrFallback(String metricKey) {
        MetricDefinition known = definitions.get(metricKey);
        if (known != null) {
            return known;
        }
        return new MetricDefinition(
                metricKey,
                "unknown-definition-v1",
                MetricValueType.TABLE_REFERENCE,
                MetricGrain.ROW,
                "ROWS",
                MetricDirection.NEUTRAL,
                FILTERED_ROWS,
                "unknown-table-fallback-v1",
                null,
                null,
                null,
                ALL_FILTERS,
                PrivacyClass.PROJECT_ROW_REFERENCE,
                "TABLE"
        );
    }

    public int size() {
        return definitions.size();
    }

    private static MetricDefinition scalar(
            String key,
            MetricGrain grain,
            String unit,
            MetricDirection direction,
            String presentation
    ) {
        return new MetricDefinition(
                key,
                METRIC_DEFINITION_VERSION,
                MetricValueType.SCALAR,
                grain,
                unit,
                direction,
                null,
                AGGREGATION_VERSION,
                null,
                null,
                null,
                ALL_FILTERS,
                PrivacyClass.PROJECT_AGGREGATE,
                presentation
        );
    }

    private static MetricDefinition rate(
            String key,
            MetricGrain grain,
            String unit,
            String denominator,
            MetricDirection direction
    ) {
        return new MetricDefinition(
                key,
                METRIC_DEFINITION_VERSION,
                MetricValueType.RATE,
                grain,
                unit,
                direction,
                denominator,
                AGGREGATION_VERSION,
                null,
                null,
                null,
                ALL_FILTERS,
                PrivacyClass.PROJECT_AGGREGATE,
                "KPI"
        );
    }

    private static MetricDefinition categories(
            String key,
            MetricGrain grain,
            String unit,
            String denominator,
            String taxonomy
    ) {
        return new MetricDefinition(
                key,
                METRIC_DEFINITION_VERSION,
                MetricValueType.CATEGORY_SERIES,
                grain,
                unit,
                MetricDirection.NEUTRAL,
                denominator,
                AGGREGATION_VERSION,
                taxonomy,
                null,
                null,
                ALL_FILTERS,
                PrivacyClass.PUBLIC_TAXONOMY,
                "CHART_TABLE"
        );
    }

    private static MetricDefinition histogram(
            String key,
            MetricGrain grain,
            String unit,
            String denominator,
            String buckets
    ) {
        return new MetricDefinition(
                key,
                METRIC_DEFINITION_VERSION,
                MetricValueType.HISTOGRAM,
                grain,
                unit,
                MetricDirection.NEUTRAL,
                denominator,
                AGGREGATION_VERSION,
                null,
                buckets,
                null,
                ALL_FILTERS,
                PrivacyClass.PUBLIC_TAXONOMY,
                "CHART_TABLE"
        );
    }

    private static MetricDefinition quantiles(String key) {
        return new MetricDefinition(
                key,
                METRIC_DEFINITION_VERSION,
                MetricValueType.QUANTILES,
                MetricGrain.ROW,
                "SCORE",
                MetricDirection.HIGHER_IS_BETTER,
                FILTERED_ROWS,
                AGGREGATION_VERSION,
                null,
                null,
                QUANTILE_METHOD_VERSION,
                ALL_FILTERS,
                PrivacyClass.PROJECT_AGGREGATE,
                "KPI_TABLE"
        );
    }

    private static void add(
            Map<String, MetricDefinition> target,
            MetricDefinition definition
    ) {
        if (target.putIfAbsent(
                definition.metricKey(),
                definition
        ) != null) {
            throw new IllegalStateException(
                    "Duplicate Push product metric " + definition.metricKey()
            );
        }
    }
}
