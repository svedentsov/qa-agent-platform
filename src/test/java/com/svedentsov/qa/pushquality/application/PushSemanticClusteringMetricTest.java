package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .SnapshotIdentity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .METRIC_CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts
        .METRIC_DEFINITION_VERSION;
import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticClusteringMetricTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> CLUSTERING_METRICS = List.of(
            "near_duplicate_rate",
            "effective_variant_count",
            "top_cluster_share",
            "semantic_cluster_size_distribution"
    );
    private final PushMetricSnapshotAssembler assembler =
            new PushMetricSnapshotAssembler(
                    new PushMetricDefinitionRegistry()
            );

    @Test
    void completedClusteringExposesPinnedFormulasAndDenominators() {
        List<MetricResult> metrics = assembler.assemble(
                identity(),
                aggregate(10, "COMPLETED", null)
        );

        MetricResult nearDuplicate = metric(
                metrics,
                "near_duplicate_rate"
        );
        assertThat(nearDuplicate.status()).isEqualTo("AVAILABLE");
        assertThat(nearDuplicate.denominatorCode())
                .isEqualTo("FILTERED_ROWS");
        assertThat(nearDuplicate.payload())
                .containsEntry("numerator", 4L)
                .containsEntry("denominator", 10L)
                .containsEntry("value", new BigDecimal("0.4000"));

        MetricResult variants = metric(
                metrics,
                "effective_variant_count"
        );
        assertThat(variants.status()).isEqualTo("AVAILABLE");
        assertThat(variants.payload())
                .containsEntry("value", new BigDecimal("3.1416"));

        MetricResult topShare = metric(metrics, "top_cluster_share");
        assertThat(topShare.status()).isEqualTo("AVAILABLE");
        assertThat(topShare.denominatorCode())
                .isEqualTo("FILTERED_ROWS");
        assertThat(topShare.payload())
                .containsEntry("numerator", 6L)
                .containsEntry("denominator", 10L)
                .containsEntry("value", new BigDecimal("0.6000"));

        MetricResult distribution = metric(
                metrics,
                "semantic_cluster_size_distribution"
        );
        assertThat(distribution.status()).isEqualTo("AVAILABLE");
        assertThat(distribution.denominatorCode())
                .isEqualTo("FILTERED_CLUSTERS");
        assertThat(distribution.totalPopulation()).isEqualTo(3);
        assertThat(distribution.evaluatedPopulation()).isEqualTo(3);
        assertThat(distribution.payload())
                .containsEntry(
                        "bucketSetVersion",
                        "semantic-cluster-size-buckets-v1"
                );
        List<?> buckets = (List<?>) distribution.payload().get("buckets");
        assertThat(buckets)
                .extracting(bucket ->
                        (Long) ((Map<?, ?>) bucket).get("count"))
                .containsExactly(1L, 2L, 0L, 0L, 0L);
    }

    @Test
    void incompleteClusteringMakesEverySemanticMetricUnavailable() {
        List<MetricResult> metrics = assembler.assemble(
                identity(),
                aggregate(
                        10,
                        "PARTIAL",
                        "VECTOR_INDEX_UNAVAILABLE"
                )
        );

        assertThat(CLUSTERING_METRICS)
                .allSatisfy(key -> {
                    MetricResult result = metric(metrics, key);
                    assertThat(result.status()).isEqualTo("N/A");
                    assertThat(result.reasonCode())
                            .isEqualTo("VECTOR_INDEX_UNAVAILABLE");
                    assertThat(result.evaluatedPopulation()).isZero();
                    assertThat(result.reasonCounts())
                            .containsEntry("NOT_EVALUATED", 10L);
                });

        List<MetricResult> notConfigured = assembler.assemble(
                identity(),
                aggregate(10, "NOT_CONFIGURED", null)
        );
        assertThat(CLUSTERING_METRICS)
                .allSatisfy(key -> assertThat(
                        metric(notConfigured, key).reasonCode()
                ).isEqualTo("SEMANTIC_CLUSTERING_NOT_CONFIGURED"));
    }

    @Test
    void completedClusteringOverEmptyFilterMakesAllMetricsEmpty() {
        List<MetricResult> metrics = assembler.assemble(
                identity(),
                aggregate(0, "COMPLETED", null)
        );

        assertThat(CLUSTERING_METRICS)
                .allSatisfy(key -> {
                    MetricResult result = metric(metrics, key);
                    assertThat(result.status()).isEqualTo("EMPTY");
                    assertThat(result.reasonCode())
                            .isEqualTo("FILTERED_POPULATION_EMPTY");
                    assertThat(result.totalPopulation()).isZero();
                    assertThat(result.evaluatedPopulation()).isZero();
                    assertThat(result.payload())
                            .containsEntry("value", null);
                });
    }

    private static AggregateFacts aggregate(
            int population,
            String clusteringStatus,
            String failureCode
    ) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("averageScore", 90);
        facts.put("scoreHistogram", List.of(0, 0, 0, 0, population));
        facts.put("exactDuplicateRows", 0);
        facts.put("clusteringStatus", clusteringStatus);
        if (failureCode != null) {
            facts.put("clusteringFailureCode", failureCode);
        }
        facts.put("nearDuplicateRows", population == 0 ? 0 : 4);
        facts.put("effectiveVariantCount", 3.141592);
        facts.put("clusteredRows", population);
        facts.put("topClusterRows", population == 0 ? 0 : 6);
        facts.put("clusterCount", population == 0 ? 0 : 3);
        facts.put(
                "clusterSizeHistogram",
                population == 0
                        ? List.of(0, 0, 0, 0, 0)
                        : List.of(1, 2, 0, 0, 0)
        );
        return new AggregateFacts(
                population,
                population,
                "PASS",
                "PASS",
                JSON.valueToTree(facts)
        );
    }

    private static MetricResult metric(
            List<MetricResult> metrics,
            String key
    ) {
        return metrics.stream()
                .filter(metric -> metric.metricKey().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private static SnapshotIdentity identity() {
        return new SnapshotIdentity(
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000001"
                ),
                1,
                Instant.parse("2026-07-30T12:00:00Z"),
                Instant.parse("2026-07-30T11:59:00Z"),
                "a".repeat(64),
                "b".repeat(64),
                METRIC_CATALOG_VERSION,
                METRIC_DEFINITION_VERSION
        );
    }
}
