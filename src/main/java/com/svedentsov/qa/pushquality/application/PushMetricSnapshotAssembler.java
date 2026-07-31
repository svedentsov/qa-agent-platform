package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricDefinition;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricStatus;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.DESCRIPTION_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.METRIC_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.PROVIDER_MARGIN_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.QUANTILE_METHOD_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.SCORE_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.TITLE_BUCKET_SET_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushMetricContracts.sha256;

/**
 * Converts bounded PostgreSQL aggregate facts into the strict 30-metric union.
 */
@Component
public final class PushMetricSnapshotAssembler {

    private static final String ROUNDING = RoundingMode.HALF_UP.name();
    private static final int RATE_PRECISION = 4;

    private final PushMetricDefinitionRegistry registry;

    public PushMetricSnapshotAssembler(
            PushMetricDefinitionRegistry registry
    ) {
        this.registry = registry;
    }

    public List<MetricResult> assemble(
            SnapshotIdentity identity,
            AggregateFacts aggregate
    ) {
        JsonNode facts = aggregate.facts();
        long population = aggregate.filteredPopulation();
        String populationFingerprint = sha256(
                identity.canonicalIdentity() + "\0population"
        );
        List<MetricResult> results = new ArrayList<>(registry.size());
        for (MetricDefinition definition : registry.definitions()) {
            results.add(metric(
                    definition,
                    identity,
                    aggregate,
                    facts,
                    population,
                    populationFingerprint
            ));
        }
        return List.copyOf(results);
    }

    private MetricResult metric(
            MetricDefinition definition,
            SnapshotIdentity identity,
            AggregateFacts aggregate,
            JsonNode facts,
            long population,
            String populationFingerprint
    ) {
        String key = definition.metricKey();
        return switch (key) {
            case "batch_system_verdict" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    textValue(aggregate.systemBatchVerdict())
            );
            case "batch_effective_verdict" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    textValue(aggregate.effectiveBatchVerdict())
            );
            case "batch_quality_score" -> population == 0
                    ? empty(definition, identity, populationFingerprint)
                    : scalar(
                            definition,
                            identity,
                            populationFingerprint,
                            population,
                            number(facts, "averageScore")
                    );
            case "total_rows" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    population
            );
            case "ready_rows" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "readyRows")
            );
            case "review_rows" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "reviewRows")
            );
            case "blocked_rows" -> scalar(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "blockedRows")
            );
            case "row_verdict_distribution" -> categories(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    objectCounts(facts.path("rowVerdicts"))
            );
            case "finding_severity_distribution" -> {
                Map<String, Long> counts = objectCounts(
                        facts.path("findingSeverities")
                );
                yield categories(
                        definition,
                        identity,
                        populationFingerprint,
                        sum(counts),
                        counts
                );
            }
            case "soft_score_quantiles" -> quantiles(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    facts.path("quantiles")
            );
            case "soft_score_histogram" -> histogram(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    SCORE_BUCKET_SET_VERSION,
                    List.of(
                            bucket("0", "50", true, false),
                            bucket("50", "65", true, false),
                            bucket("65", "80", true, false),
                            bucket("80", "90", true, false),
                            bucket("90", "100", true, true)
                    ),
                    longArray(facts.path("scoreHistogram"))
            );
            case "quality_dimension_summary" -> dimensionSummary(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    facts.path("qualityDimensions")
            );
            case "issue_code_distribution" -> {
                Map<String, Long> counts = objectCounts(
                        facts.path("issueCodes")
                );
                yield categories(
                        definition,
                        identity,
                        populationFingerprint,
                        sum(counts),
                        counts
                );
            }
            case "claim_type_distribution",
                 "detected_language_distribution",
                 "cta_distribution",
                 "topic_distribution",
                 "discount_distribution",
                 "tone_distribution" -> unavailable(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    "SEMANTIC_PHASE_NOT_AVAILABLE"
            );
            case "title_grapheme_histogram" -> measuredHistogram(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "titleEvaluated"),
                    TITLE_BUCKET_SET_VERSION,
                    List.of(
                            bucket("0", "20", true, false),
                            bucket("20", "40", true, false),
                            bucket("40", "60", true, false),
                            bucket("60", "80", true, false),
                            bucket("80", "120", true, false),
                            bucket("120", null, true, false)
                    ),
                    longArray(facts.path("titleHistogram")),
                    "CONTENT_MEASUREMENTS_NOT_AVAILABLE"
            );
            case "description_grapheme_histogram" -> measuredHistogram(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "descriptionEvaluated"),
                    DESCRIPTION_BUCKET_SET_VERSION,
                    List.of(
                            bucket("0", "50", true, false),
                            bucket("50", "100", true, false),
                            bucket("100", "150", true, false),
                            bucket("150", "200", true, false),
                            bucket("200", "240", true, false),
                            bucket("240", null, true, false)
                    ),
                    longArray(facts.path("descriptionHistogram")),
                    "CONTENT_MEASUREMENTS_NOT_AVAILABLE"
            );
            case "provider_limit_margin_histogram" -> measuredHistogram(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "providerMarginEvaluated"),
                    PROVIDER_MARGIN_BUCKET_SET_VERSION,
                    List.of(
                            bucket(null, "0", false, false),
                            bucket("0", "10", true, false),
                            bucket("10", "25", true, false),
                            bucket("25", "50", true, false),
                            bucket("50", null, true, false)
                    ),
                    longArray(facts.path("providerMarginHistogram")),
                    "PROVIDER_HARD_LIMIT_NOT_CONFIGURED"
            );
            case "exact_duplicate_rate" -> rate(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "exactDuplicateRows")
            );
            case "near_duplicate_rate" -> clusteringAvailable(facts)
                    ? rate(
                            definition,
                            identity,
                            populationFingerprint,
                            population,
                            longValue(facts, "nearDuplicateRows")
                    )
                    : unavailable(
                            definition,
                            identity,
                            populationFingerprint,
                            population,
                            clusteringReason(facts)
                    );
            case "effective_variant_count" -> {
                if (!clusteringAvailable(facts)) {
                    yield unavailable(
                            definition,
                            identity,
                            populationFingerprint,
                            population,
                            clusteringReason(facts)
                    );
                }
                yield population == 0
                        ? empty(
                                definition,
                                identity,
                                populationFingerprint
                        )
                        : scalar(
                                definition,
                                identity,
                                populationFingerprint,
                                population,
                                number(
                                        facts,
                                        "effectiveVariantCount"
                                )
                        );
            }
            case "top_cluster_share" -> {
                long clustered = longValue(facts, "clusteredRows");
                yield !clusteringAvailable(facts)
                        ? unavailable(
                                definition,
                                identity,
                                populationFingerprint,
                                population,
                                clusteringReason(facts)
                        )
                        : rate(
                                definition,
                                identity,
                                populationFingerprint,
                                population,
                                longValue(facts, "topClusterRows")
                        );
            }
            case "semantic_cluster_size_distribution" -> {
                long clusters = longValue(facts, "clusterCount");
                yield !clusteringAvailable(facts)
                        ? unavailable(
                                definition,
                                identity,
                                populationFingerprint,
                                population,
                                clusteringReason(facts)
                        )
                        : histogram(
                                definition,
                                identity,
                                populationFingerprint,
                                clusters,
                                definition.bucketSetVersion(),
                                List.of(
                                        bucket("1", "1", true, true),
                                        bucket("2", "5", true, true),
                                        bucket("6", "10", true, true),
                                        bucket("11", "25", true, true),
                                        bucket("25", null, false, false)
                                ),
                                longArray(
                                        facts.path(
                                                "clusterSizeHistogram"
                                        )
                                )
                        );
            }
            case "not_evaluated_dimension_distribution" -> unavailable(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    "SEMANTIC_DIMENSIONS_NOT_REGISTERED"
            );
            case "hard_gate_rule_distribution" -> {
                Map<String, Long> counts = objectCounts(
                        facts.path("hardGateRules")
                );
                yield categories(
                        definition,
                        identity,
                        populationFingerprint,
                        sum(counts),
                        counts
                );
            }
            case "outlier_rows" -> table(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    longValue(facts, "outlierRows")
            );
            default -> unavailable(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    "UNKNOWN_METRIC_DEFINITION"
            );
        };
    }

    private static MetricResult scalar(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            Object value
    ) {
        Map<String, Object> payload = nullableMap("value", value);
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                population,
                population,
                population,
                Map.of(),
                null,
                payload
        );
    }

    private static MetricResult rate(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long denominator,
            long numerator
    ) {
        if (denominator == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        BigDecimal value = BigDecimal.valueOf(numerator)
                .divide(
                        BigDecimal.valueOf(denominator),
                        RATE_PRECISION,
                        RoundingMode.HALF_UP
                );
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                denominator,
                denominator,
                denominator,
                Map.of(),
                null,
                Map.of(
                        "value", value,
                        "numerator", numerator,
                        "denominator", denominator
                )
        );
    }

    private static MetricResult categories(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long denominator,
            Map<String, Long> counts
    ) {
        if (denominator == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        List<Map<String, Object>> buckets = topTen(counts, denominator);
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                denominator,
                denominator,
                denominator,
                Map.of(),
                null,
                Map.of(
                        "taxonomyVersion",
                        definition.taxonomyVersion(),
                        "denominator",
                        denominator,
                        "buckets",
                        buckets
                )
        );
    }

    private static MetricResult quantiles(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            JsonNode quantiles
    ) {
        long sampleCount = quantiles.path("sampleCount").asLong();
        if (population == 0 || sampleCount == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("quantileMethodVersion", QUANTILE_METHOD_VERSION);
        payload.put("p10", decimal(quantiles.path("p10")));
        payload.put("p50", decimal(quantiles.path("p50")));
        payload.put("p90", decimal(quantiles.path("p90")));
        payload.put("sampleCount", sampleCount);
        return result(
                definition,
                identity,
                populationFingerprint,
                sampleCount == population
                        ? MetricStatus.AVAILABLE
                        : MetricStatus.PARTIAL,
                population,
                population,
                sampleCount,
                sampleCount == population
                        ? Map.of()
                        : Map.of(
                                "NOT_EVALUATED",
                                population - sampleCount
                        ),
                null,
                payload
        );
    }

    private static MetricResult measuredHistogram(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            long evaluated,
            String bucketSetVersion,
            List<Map<String, Object>> definitions,
            List<Long> counts,
            String unavailableReason
    ) {
        if (population == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        if (evaluated == 0) {
            return unavailable(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    unavailableReason
            );
        }
        MetricResult available = histogram(
                definition,
                identity,
                populationFingerprint,
                evaluated,
                bucketSetVersion,
                definitions,
                counts
        );
        if (evaluated == population) {
            return available;
        }
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.PARTIAL,
                population,
                population,
                evaluated,
                Map.of("NOT_EVALUATED", population - evaluated),
                null,
                available.payload()
        );
    }

    private static MetricResult histogram(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            String bucketSetVersion,
            List<Map<String, Object>> definitions,
            List<Long> counts
    ) {
        if (population == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        if (definitions.size() != counts.size()) {
            throw new IllegalStateException(
                    "Push metric histogram shape is invalid"
            );
        }
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (int index = 0; index < definitions.size(); index++) {
            Map<String, Object> bucket = new LinkedHashMap<>(
                    definitions.get(index)
            );
            bucket.put("count", counts.get(index));
            buckets.add(java.util.Collections.unmodifiableMap(bucket));
        }
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                population,
                population,
                population,
                Map.of(),
                null,
                Map.of(
                        "bucketSetVersion", bucketSetVersion,
                        "buckets", List.copyOf(buckets),
                        "underflow", 0,
                        "overflow", 0
                )
        );
    }

    private static MetricResult dimensionSummary(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            JsonNode dimensions
    ) {
        if (population == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        List<Map<String, Object>> buckets = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> fields = dimensions.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            buckets.add(Map.of(
                    "key", field.getKey().toUpperCase(),
                    "value", decimal(field.getValue())
            ));
        }
        buckets.sort(Comparator.comparing(value ->
                value.get("key").toString()));
        if (buckets.isEmpty()) {
            return unavailable(
                    definition,
                    identity,
                    populationFingerprint,
                    population,
                    "QUALITY_DIMENSIONS_NOT_AVAILABLE"
            );
        }
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                population,
                population,
                population,
                Map.of(),
                null,
                Map.of(
                        "taxonomyVersion",
                        definition.taxonomyVersion(),
                        "buckets",
                        List.copyOf(buckets)
                )
        );
    }

    private static MetricResult table(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            long rows
    ) {
        if (population == 0) {
            return empty(definition, identity, populationFingerprint);
        }
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.AVAILABLE,
                population,
                population,
                population,
                Map.of(),
                null,
                Map.of(
                        "tableUrl",
                        "/api/v1/push-evaluations/"
                                + identity.runId()
                                + "/rows?outliers=true",
                        "stableSort", "rowNumber,rowId",
                        "totalRowCount", rows
                )
        );
    }

    private static MetricResult unavailable(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            long population,
            String reason
    ) {
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.NA,
                population,
                population,
                0,
                Map.of("NOT_EVALUATED", population),
                reason,
                nullableMap("value", null)
        );
    }

    private static MetricResult empty(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint
    ) {
        return result(
                definition,
                identity,
                populationFingerprint,
                MetricStatus.EMPTY,
                0,
                0,
                0,
                Map.of(),
                "FILTERED_POPULATION_EMPTY",
                nullableMap("value", null)
        );
    }

    private static MetricResult result(
            MetricDefinition definition,
            SnapshotIdentity identity,
            String populationFingerprint,
            MetricStatus status,
            long total,
            long eligible,
            long evaluated,
            Map<String, Long> reasonCounts,
            String reasonCode,
            Map<String, Object> payload
    ) {
        return new MetricResult(
                METRIC_SCHEMA_VERSION,
                definition.metricKey(),
                definition.definitionVersion(),
                definition.valueType(),
                definition.grain(),
                definition.unit(),
                status.apiValue(),
                total,
                eligible,
                evaluated,
                definition.denominatorCode(),
                ROUNDING,
                RATE_PRECISION,
                reasonCounts,
                reasonCode,
                identity.configFingerprint(),
                populationFingerprint,
                payload
        );
    }

    private static List<Map<String, Object>> topTen(
            Map<String, Long> counts,
            long denominator
    ) {
        List<Map.Entry<String, Long>> ordered = counts.entrySet()
                .stream()
                .sorted(Map.Entry.<String, Long>comparingByValue()
                        .reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .toList();
        List<Map<String, Object>> result = new ArrayList<>();
        long other = 0;
        for (int index = 0; index < ordered.size(); index++) {
            Map.Entry<String, Long> entry = ordered.get(index);
            if (index < 10) {
                result.add(category(
                        entry.getKey(),
                        entry.getValue(),
                        denominator
                ));
            } else {
                other += entry.getValue();
            }
        }
        if (other > 0) {
            result.add(category("Other", other, denominator));
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> category(
            String key,
            long count,
            long denominator
    ) {
        return Map.of(
                "key", key,
                "count", count,
                "rate", BigDecimal.valueOf(count).divide(
                        BigDecimal.valueOf(denominator),
                        RATE_PRECISION,
                        RoundingMode.HALF_UP
                )
        );
    }

    private static Map<String, Object> bucket(
            String lower,
            String upper,
            boolean lowerInclusive,
            boolean upperInclusive
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("lower", lower);
        value.put("upper", upper);
        value.put("lowerInclusive", lowerInclusive);
        value.put("upperInclusive", upperInclusive);
        return java.util.Collections.unmodifiableMap(value);
    }

    private static Map<String, Object> nullableMap(
            String key,
            Object value
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(key, value);
        return java.util.Collections.unmodifiableMap(result);
    }

    private static Map<String, Long> objectCounts(JsonNode object) {
        Map<String, Long> values = new LinkedHashMap<>();
        if (object != null && object.isObject()) {
            object.fields().forEachRemaining(entry ->
                    values.put(entry.getKey(), entry.getValue().asLong()));
        }
        return java.util.Collections.unmodifiableMap(values);
    }

    private static List<Long> longArray(JsonNode array) {
        List<Long> values = new ArrayList<>();
        if (array != null && array.isArray()) {
            array.forEach(value -> values.add(value.asLong()));
        }
        return List.copyOf(values);
    }

    private static long longValue(JsonNode facts, String field) {
        return facts.path(field).asLong();
    }

    private static boolean clusteringAvailable(JsonNode facts) {
        return "COMPLETED".equals(
                facts.path("clusteringStatus").asText()
        );
    }

    private static String clusteringReason(JsonNode facts) {
        String failure = facts.path("clusteringFailureCode").asText();
        if (failure.matches("[A-Z][A-Z0-9_]{0,79}")) {
            return failure;
        }
        String status = facts.path("clusteringStatus").asText();
        return switch (status) {
            case "PARTIAL" -> "SEMANTIC_CLUSTERING_PARTIAL";
            case "FAILED" -> "SEMANTIC_CLUSTERING_FAILED";
            case "NOT_CONFIGURED" ->
                    "SEMANTIC_CLUSTERING_NOT_CONFIGURED";
            default -> "SEMANTIC_CLUSTERING_NOT_AVAILABLE";
        };
    }

    private static BigDecimal number(JsonNode facts, String field) {
        return decimal(facts.path(field));
    }

    private static BigDecimal decimal(JsonNode value) {
        return value == null || value.isNull() || value.isMissingNode()
                ? null
                : value.decimalValue().setScale(
                        4,
                        RoundingMode.HALF_UP
                );
    }

    private static String textValue(String value) {
        return value;
    }

    private static long sum(Map<String, Long> counts) {
        return counts.values().stream()
                .mapToLong(Long::longValue)
                .sum();
    }
}
