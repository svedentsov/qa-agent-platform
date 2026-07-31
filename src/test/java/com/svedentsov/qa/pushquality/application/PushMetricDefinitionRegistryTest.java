package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricValueType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_DEFINITION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushMetricDefinitionRegistryTest {

    @Test
    void exposesTheExactThirtyMetricStrictUnion() {
        var registry = new PushMetricDefinitionRegistry();

        assertThat(registry.definitions()).hasSize(30);
        assertThat(registry.definitions())
                .extracting(definition -> definition.metricKey())
                .containsExactly(
                        "batch_system_verdict",
                        "batch_effective_verdict",
                        "batch_quality_score",
                        "total_rows",
                        "ready_rows",
                        "review_rows",
                        "blocked_rows",
                        "row_verdict_distribution",
                        "finding_severity_distribution",
                        "soft_score_quantiles",
                        "soft_score_histogram",
                        "quality_dimension_summary",
                        "issue_code_distribution",
                        "claim_type_distribution",
                        "detected_language_distribution",
                        "cta_distribution",
                        "topic_distribution",
                        "discount_distribution",
                        "tone_distribution",
                        "title_grapheme_histogram",
                        "description_grapheme_histogram",
                        "provider_limit_margin_histogram",
                        "exact_duplicate_rate",
                        "near_duplicate_rate",
                        "effective_variant_count",
                        "top_cluster_share",
                        "semantic_cluster_size_distribution",
                        "not_evaluated_dimension_distribution",
                        "hard_gate_rule_distribution",
                        "outlier_rows"
                );
        assertThat(registry.require("exact_duplicate_rate").valueType())
                .isEqualTo(MetricValueType.RATE);
        assertThat(registry.require("exact_duplicate_rate").denominatorCode())
                .isEqualTo("FILTERED_ROWS");
        assertThat(registry.require("soft_score_histogram").bucketSetVersion())
                .isEqualTo("soft-score-buckets-v1");
        assertThatThrownBy(() -> registry.require("unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UNKNOWN_METRIC_KEY");
        assertThat(registry.definitionOrFallback("future_metric").valueType())
                .isEqualTo(MetricValueType.TABLE_REFERENCE);
    }

    @Test
    void typedFilterCanonicalizesCaseOrderDuplicatesAndRanges() {
        PushEvaluationFilter first = new PushEvaluationFilter(
                List.of("review", "BLOCK", "review"),
                List.of(),
                List.of("high"),
                List.of("pii_confirmed", "RECIPIENT_ID_EXPOSED"),
                List.of(),
                List.of(),
                BigDecimal.valueOf(65),
                BigDecimal.valueOf(90),
                List.of("RU", "en-us"),
                true,
                null,
                List.of("not_requested"),
                List.of("pending"),
                List.of("android"),
                List.of("fcm")
        );
        PushEvaluationFilter second = new PushEvaluationFilter(
                List.of("BLOCK", "REVIEW"),
                List.of(),
                List.of("HIGH"),
                List.of("RECIPIENT_ID_EXPOSED", "PII_CONFIRMED"),
                List.of(),
                List.of(),
                new BigDecimal("65.0"),
                new BigDecimal("90.00"),
                List.of("en-US", "ru"),
                true,
                null,
                List.of("NOT_REQUESTED"),
                List.of("PENDING"),
                List.of("ANDROID"),
                List.of("FCM")
        );

        assertThat(first).isEqualTo(second);
        assertThat(first.fingerprint()).isEqualTo(second.fingerprint());
        assertThat(first.systemVerdicts())
                .containsExactly("BLOCK", "REVIEW");
        assertThat(first.languages()).containsExactly("en-us", "ru");
        assertThat(first.asMap()).doesNotContainKeys(
                "effectiveVerdicts",
                "outliers"
        );
        assertThatThrownBy(() -> new PushEvaluationFilter(
                List.of("UNKNOWN"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PushEvaluationFilter(
                List.of(),
                List.of(),
                List.of(),
                java.util.stream.IntStream.range(0, 101)
                        .mapToObj(index -> "RULE_" + index)
                        .toList(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FILTER_CARDINALITY_EXCEEDED");
    }

    @Test
    void assemblerDistinguishesZeroUnavailablePartialAndEmpty() {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("averageScore", 75);
        facts.put("readyRows", 2);
        facts.put("reviewRows", 1);
        facts.put("blockedRows", 1);
        facts.put("rowVerdicts", Map.of("PASS", 2, "REVIEW", 1, "BLOCK", 1));
        facts.put("findingSeverities", Map.of("HIGH", 1));
        facts.put("issueCodes", Map.of("REQUIRES_FACT_CHECK", 1));
        facts.put("hardGateRules", Map.of());
        facts.put("quantiles", Map.of(
                "p10", 50,
                "p50", 75,
                "p90", 95,
                "sampleCount", 4
        ));
        facts.put("scoreHistogram", List.of(0, 1, 1, 1, 1));
        facts.put("titleHistogram", List.of(1, 2, 1, 0, 0, 0));
        facts.put("titleEvaluated", 4);
        facts.put("descriptionHistogram", List.of(1, 2, 0, 0, 0, 0));
        facts.put("descriptionEvaluated", 3);
        facts.put("providerMarginHistogram", List.of(0, 1, 1, 0, 0));
        facts.put("providerMarginEvaluated", 2);
        facts.put("exactDuplicateRows", 2);
        facts.put("effectiveVariantCount", 3);
        facts.put("clusteredRows", 0);
        facts.put("topClusterRows", 0);
        facts.put("clusterSizeHistogram", List.of(0, 0, 0, 0, 0));
        facts.put("qualityDimensions", Map.of("clarity", 80));
        facts.put("outlierRows", 1);
        var aggregate = new AggregateFacts(
                4,
                4,
                "REVIEW",
                "BLOCK",
                mapper.valueToTree(facts)
        );
        SnapshotIdentity identity = new SnapshotIdentity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                Instant.parse("2026-07-28T12:00:00Z"),
                Instant.parse("2026-07-28T11:59:00Z"),
                "a".repeat(64),
                "b".repeat(64),
                METRIC_CATALOG_VERSION,
                METRIC_DEFINITION_VERSION
        );
        var assembler = new PushMetricSnapshotAssembler(
                new PushMetricDefinitionRegistry()
        );

        var metrics = assembler.assemble(identity, aggregate);

        assertThat(metrics).hasSize(30);
        assertThat(metrics).extracting(metric -> metric.metricKey())
                .doesNotHaveDuplicates();
        var duplicateRate = metrics.stream()
                .filter(metric -> metric.metricKey()
                        .equals("exact_duplicate_rate"))
                .findFirst()
                .orElseThrow();
        assertThat(duplicateRate.status()).isEqualTo("AVAILABLE");
        assertThat(duplicateRate.payload())
                .containsEntry("numerator", 2L)
                .containsEntry("denominator", 4L)
                .containsEntry("value", new BigDecimal("0.5000"));
        var language = metrics.stream()
                .filter(metric -> metric.metricKey()
                        .equals("detected_language_distribution"))
                .findFirst()
                .orElseThrow();
        assertThat(language.status()).isEqualTo("N/A");
        assertThat(language.reasonCode())
                .isEqualTo("SEMANTIC_PHASE_NOT_AVAILABLE");
        assertThat(language.payload()).containsEntry("value", null);
        var descriptions = metrics.stream()
                .filter(metric -> metric.metricKey()
                        .equals("description_grapheme_histogram"))
                .findFirst()
                .orElseThrow();
        assertThat(descriptions.status()).isEqualTo("PARTIAL");
        assertThat(descriptions.evaluatedPopulation()).isEqualTo(3);
    }

    @Test
    void flattenedMetricUnionSurvivesSnapshotJsonRoundTrip()
            throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        MetricResult original = new MetricResult(
                "1",
                "exact_duplicate_rate",
                "1",
                MetricValueType.RATE,
                com.svedentsov.qa.pushquality.domain.PushMetricContracts
                        .MetricGrain.ROW,
                "RATE",
                "AVAILABLE",
                4,
                4,
                4,
                "FILTERED_ROWS",
                "HALF_UP",
                4,
                Map.of(),
                null,
                "a".repeat(64),
                "b".repeat(64),
                Map.of(
                        "value", new BigDecimal("0.5000"),
                        "numerator", 2L,
                        "denominator", 4L
                )
        );

        String json = mapper.writeValueAsString(original);
        MetricResult restored = mapper.readValue(json, MetricResult.class);

        assertThat(json).contains("\"value\":0.5000")
                .doesNotContain("\"payload\"");
        assertThat(restored.payload())
                .containsEntry("numerator", 2)
                .containsEntry("denominator", 4);
        assertThat(new BigDecimal(
                restored.payload().get("value").toString()
        )).isEqualByComparingTo("0.5000");
        assertThatThrownBy(() -> new MetricResult(
                "1",
                "exact_duplicate_rate",
                "1",
                MetricValueType.RATE,
                com.svedentsov.qa.pushquality.domain.PushMetricContracts
                        .MetricGrain.ROW,
                "RATE",
                "AVAILABLE",
                4,
                4,
                4,
                "FILTERED_ROWS",
                "HALF_UP",
                4,
                Map.of(),
                null,
                "a".repeat(64),
                "b".repeat(64),
                Map.of("value", BigDecimal.ZERO)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("union payload");
    }
}
