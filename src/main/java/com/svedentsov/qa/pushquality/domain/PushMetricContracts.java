package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.metrics.PushMetricContractPolicy;

import java.math.BigDecimal;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.metrics.PushMetricContractPolicy.*;

/**
 * Canonical product-metric, filter and immutable dashboard-snapshot contracts.
 */
public final class PushMetricContracts {

    public static final String METRIC_CATALOG_VERSION =
            "push-product-metrics-v1";
    public static final String FILTER_SCHEMA_VERSION =
            "push-evaluation-filter-v1";
    public static final String METRIC_SCHEMA_VERSION = "1";
    public static final String METRIC_DEFINITION_VERSION = "1";
    public static final String QUANTILE_METHOD_VERSION =
            "quantile-cont-v1";
    public static final String SCORE_BUCKET_SET_VERSION =
            "soft-score-buckets-v1";
    public static final String TITLE_BUCKET_SET_VERSION =
            "title-graphemes-buckets-v1";
    public static final String DESCRIPTION_BUCKET_SET_VERSION =
            "description-graphemes-buckets-v1";
    public static final String PROVIDER_MARGIN_BUCKET_SET_VERSION =
            "provider-margin-buckets-v1";
    public static final String ROW_VERDICT_TAXONOMY_VERSION =
            "row-verdict-v1";
    public static final String FINDING_SEVERITY_TAXONOMY_VERSION =
            "finding-severity-v1";
    public static final String ISSUE_CODE_TAXONOMY_VERSION =
            "push-issue-code-v1";

    private PushMetricContracts() {
    }

    public enum MetricValueType {
        SCALAR,
        RATE,
        HISTOGRAM,
        QUANTILES,
        CATEGORY_SERIES,
        TIME_SERIES,
        TABLE_REFERENCE
    }

    public enum MetricGrain {
        ROW,
        FINDING,
        CLUSTER,
        RUN
    }

    public enum MetricStatus {
        AVAILABLE,
        PARTIAL,
        NA,
        EMPTY;

        public String apiValue() {
            return this == NA ? "N/A" : name();
        }
    }

    public enum MetricDirection {
        HIGHER_IS_BETTER,
        LOWER_IS_BETTER,
        NEUTRAL
    }

    public enum PrivacyClass {
        PUBLIC_TAXONOMY,
        PROJECT_AGGREGATE,
        PROJECT_ROW_REFERENCE
    }

    public enum FilterFacet {
        SYSTEM_VERDICT,
        EFFECTIVE_VERDICT,
        SEVERITY,
        RULE_CODE,
        CLAIM_TYPE,
        CLUSTER_ID,
        SCORE_RANGE,
        LANGUAGE,
        DUPLICATE,
        OUTLIER,
        SEMANTIC_STATE,
        REVIEW_STATE,
        PLATFORM,
        PROVIDER
    }

    public record MetricDefinition(
            String metricKey,
            String definitionVersion,
            MetricValueType valueType,
            MetricGrain grain,
            String unit,
            MetricDirection direction,
            String denominatorCode,
            String aggregationVersion,
            String taxonomyVersion,
            String bucketSetVersion,
            String quantileMethodVersion,
            Set<FilterFacet> supportedFilters,
            PrivacyClass privacyClass,
            String presentation
    ) {

        public MetricDefinition {
            metricKey = code(metricKey, "metricKey", 120, false);
            definitionVersion = code(
                    definitionVersion,
                    "definitionVersion",
                    80,
                    true
            );
            Objects.requireNonNull(valueType, "valueType");
            Objects.requireNonNull(grain, "grain");
            unit = code(unit, "unit", 40, true);
            Objects.requireNonNull(direction, "direction");
            denominatorCode = nullableCode(
                    denominatorCode,
                    "denominatorCode",
                    80,
                    true
            );
            aggregationVersion = code(
                    aggregationVersion,
                    "aggregationVersion",
                    80,
                    true
            );
            taxonomyVersion = nullableCode(
                    taxonomyVersion,
                    "taxonomyVersion",
                    80,
                    true
            );
            bucketSetVersion = nullableCode(
                    bucketSetVersion,
                    "bucketSetVersion",
                    80,
                    true
            );
            quantileMethodVersion = nullableCode(
                    quantileMethodVersion,
                    "quantileMethodVersion",
                    80,
                    true
            );
            supportedFilters = Set.copyOf(
                    supportedFilters == null ? Set.of() : supportedFilters
            );
            Objects.requireNonNull(privacyClass, "privacyClass");
            presentation = code(
                    presentation,
                    "presentation",
                    32,
                    true
            );
            if (valueType == MetricValueType.RATE
                    && denominatorCode == null) {
                throw new IllegalArgumentException(
                        "rate metric requires a denominator"
                );
            }
            if (valueType == MetricValueType.HISTOGRAM
                    && bucketSetVersion == null) {
                throw new IllegalArgumentException(
                        "histogram metric requires a bucket set"
                );
            }
            if (valueType == MetricValueType.QUANTILES
                    && quantileMethodVersion == null) {
                throw new IllegalArgumentException(
                        "quantile metric requires a method"
                );
            }
        }

        public String comparabilityKey() {
            return sha256(canonical(List.of(
                    metricKey,
                    definitionVersion,
                    valueType.name(),
                    grain.name(),
                    unit,
                    Objects.toString(denominatorCode, ""),
                    aggregationVersion,
                    Objects.toString(taxonomyVersion, ""),
                    Objects.toString(bucketSetVersion, ""),
                    Objects.toString(quantileMethodVersion, "")
            )));
        }
    }

    public record PushEvaluationFilter(
            List<String> systemVerdicts,
            List<String> effectiveVerdicts,
            List<String> severities,
            List<String> ruleCodes,
            List<String> claimTypes,
            List<UUID> clusterIds,
            BigDecimal minimumScore,
            BigDecimal maximumScore,
            List<String> languages,
            Boolean duplicates,
            Boolean outliers,
            List<String> semanticStates,
            List<String> reviewStates,
            List<String> platforms,
            List<String> providers
    ) {

        private static final int MAX_TOTAL_VALUES = 256;
        private static final Set<String> VERDICTS =
                Set.of("PASS", "WARN", "REVIEW", "BLOCK");
        private static final Set<String> SEVERITIES = Set.of(
                "INFO", "LOW", "MEDIUM", "HIGH", "CRITICAL"
        );
        private static final Set<String> SEMANTIC_STATES = Set.of(
                "NOT_REQUESTED", "QUEUED", "RUNNING", "COMPLETED",
                "PARTIAL", "ABSTAINED", "FAILED", "UNCALIBRATED"
        );
        private static final Set<String> REVIEW_STATES = Set.of(
                "UNREVIEWED", "PENDING", "APPROVED",
                "REJECTED", "OVERRIDDEN"
        );

        public PushEvaluationFilter {
            systemVerdicts = enums(
                    systemVerdicts,
                    VERDICTS,
                    "systemVerdicts"
            );
            effectiveVerdicts = enums(
                    effectiveVerdicts,
                    VERDICTS,
                    "effectiveVerdicts"
            );
            severities = enums(severities, SEVERITIES, "severities");
            ruleCodes = codes(ruleCodes, "ruleCodes", true);
            claimTypes = codes(claimTypes, "claimTypes", true);
            clusterIds = uuids(clusterIds);
            minimumScore = score(minimumScore, "minimumScore");
            maximumScore = score(maximumScore, "maximumScore");
            if (minimumScore != null
                    && maximumScore != null
                    && minimumScore.compareTo(maximumScore) > 0) {
                throw new IllegalArgumentException(
                        "minimumScore cannot exceed maximumScore"
                );
            }
            languages = PushMetricContractPolicy.languages(languages);
            semanticStates = enums(
                    semanticStates,
                    SEMANTIC_STATES,
                    "semanticStates"
            );
            reviewStates = enums(
                    reviewStates,
                    REVIEW_STATES,
                    "reviewStates"
            );
            platforms = codes(platforms, "platforms", true);
            providers = codes(providers, "providers", true);
            int totalValues = systemVerdicts.size()
                    + effectiveVerdicts.size()
                    + severities.size()
                    + ruleCodes.size()
                    + claimTypes.size()
                    + clusterIds.size()
                    + languages.size()
                    + semanticStates.size()
                    + reviewStates.size()
                    + platforms.size()
                    + providers.size();
            if (totalValues > MAX_TOTAL_VALUES) {
                throw new IllegalArgumentException(
                        "FILTER_CARDINALITY_EXCEEDED"
                );
            }
        }

        public static PushEvaluationFilter unfiltered() {
            return new PushEvaluationFilter(
                    List.of(),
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
            );
        }

        public boolean empty() {
            return systemVerdicts.isEmpty()
                    && effectiveVerdicts.isEmpty()
                    && severities.isEmpty()
                    && ruleCodes.isEmpty()
                    && claimTypes.isEmpty()
                    && clusterIds.isEmpty()
                    && minimumScore == null
                    && maximumScore == null
                    && languages.isEmpty()
                    && duplicates == null
                    && outliers == null
                    && semanticStates.isEmpty()
                    && reviewStates.isEmpty()
                    && platforms.isEmpty()
                    && providers.isEmpty();
        }

        public Map<String, Object> asMap() {
            Map<String, Object> values = new LinkedHashMap<>();
            put(values, "systemVerdicts", systemVerdicts);
            put(values, "effectiveVerdicts", effectiveVerdicts);
            put(values, "severities", severities);
            put(values, "ruleCodes", ruleCodes);
            put(values, "claimTypes", claimTypes);
            if (!clusterIds.isEmpty()) {
                values.put(
                        "clusterIds",
                        clusterIds.stream().map(UUID::toString).toList()
                );
            }
            if (minimumScore != null) {
                values.put("minimumScore", minimumScore);
            }
            if (maximumScore != null) {
                values.put("maximumScore", maximumScore);
            }
            put(values, "languages", languages);
            if (duplicates != null) {
                values.put("duplicates", duplicates);
            }
            if (outliers != null) {
                values.put("outliers", outliers);
            }
            put(values, "semanticStates", semanticStates);
            put(values, "reviewStates", reviewStates);
            put(values, "platforms", platforms);
            put(values, "providers", providers);
            return java.util.Collections.unmodifiableMap(values);
        }

        public String fingerprint() {
            List<String> parts = new ArrayList<>();
            asMap().forEach((key, value) -> {
                parts.add(key);
                parts.add(value.toString());
            });
            return sha256(canonical(parts));
        }
    }

    @JsonDeserialize(using = MetricResultDeserializer.class)
    public record MetricResult(
            String schemaVersion,
            String metricKey,
            String definitionVersion,
            MetricValueType valueType,
            MetricGrain grain,
            String unit,
            String status,
            long totalPopulation,
            long eligiblePopulation,
            long evaluatedPopulation,
            String denominatorCode,
            String roundingMode,
            int precision,
            Map<String, Long> reasonCounts,
            String reasonCode,
            String configFingerprint,
            String populationFingerprint,
            @JsonIgnore Map<String, Object> payload
    ) {

        public MetricResult {
            schemaVersion = code(
                    schemaVersion,
                    "schemaVersion",
                    20,
                    true
            );
            metricKey = code(metricKey, "metricKey", 120, false);
            definitionVersion = code(
                    definitionVersion,
                    "definitionVersion",
                    80,
                    true
            );
            Objects.requireNonNull(valueType, "valueType");
            Objects.requireNonNull(grain, "grain");
            unit = code(unit, "unit", 40, true);
            if (!Set.of("AVAILABLE", "PARTIAL", "N/A", "EMPTY")
                    .contains(status)) {
                throw new IllegalArgumentException(
                        "metric status is invalid"
                );
            }
            if (totalPopulation < 0
                    || eligiblePopulation < 0
                    || evaluatedPopulation < 0
                    || eligiblePopulation > totalPopulation
                    || evaluatedPopulation > eligiblePopulation) {
                throw new IllegalArgumentException(
                        "metric populations are invalid"
                );
            }
            denominatorCode = nullableCode(
                    denominatorCode,
                    "denominatorCode",
                    80,
                    true
            );
            roundingMode = code(
                    roundingMode,
                    "roundingMode",
                    20,
                    true
            );
            if (precision < 0 || precision > 12) {
                throw new IllegalArgumentException(
                        "metric precision is invalid"
                );
            }
            reasonCounts = Map.copyOf(
                    reasonCounts == null ? Map.of() : reasonCounts
            );
            if (reasonCounts.size() > 32
                    || reasonCounts.entrySet().stream().anyMatch(entry ->
                    entry.getKey() == null
                            || entry.getKey().isBlank()
                            || entry.getKey().length() > 80
                            || entry.getValue() == null
                            || entry.getValue() < 0)) {
                throw new IllegalArgumentException(
                        "metric reason counts are invalid"
                );
            }
            reasonCode = nullableCode(
                    reasonCode,
                    "reasonCode",
                    80,
                    true
            );
            hash(configFingerprint, "configFingerprint");
            hash(populationFingerprint, "populationFingerprint");
            payload = java.util.Collections.unmodifiableMap(
                    new LinkedHashMap<>(
                            payload == null ? Map.of() : payload
                    )
            );
            if (("N/A".equals(status) || "EMPTY".equals(status))
                    && reasonCode == null) {
                throw new IllegalArgumentException(
                        "unavailable metric requires a reason"
                );
            }
            if ("N/A".equals(status) || "EMPTY".equals(status)) {
                if (!payload.containsKey("value")
                        || payload.get("value") != null) {
                    throw new IllegalArgumentException(
                            "unavailable metric value must be null"
                    );
                }
            } else {
                validateMetricPayload(valueType, payload);
            }
        }

        @JsonAnyGetter
        public Map<String, Object> unionPayload() {
            return payload;
        }
    }

    /**
     * Restores the flattened discriminated-union payload used by the public
     * metric JSON contract. Dashboard snapshots persist that same canonical
     * JSON, so decoding must retain every type-specific field.
     */
    public static final class MetricResultDeserializer
            extends StdDeserializer<MetricResult> {

        private final com.svedentsov.qa.pushquality.domain.metrics
                .PushMetricResultDeserializer delegate =
                new com.svedentsov.qa.pushquality.domain.metrics
                        .PushMetricResultDeserializer();

        public MetricResultDeserializer() {
            super(MetricResult.class);
        }

        @Override
        public MetricResult deserialize(
                JsonParser parser,
                com.fasterxml.jackson.databind.DeserializationContext context
        ) throws IOException {
            return delegate.deserialize(parser, context);
        }
    }

    public record DashboardPayload(
            UUID runId,
            long runDecisionVersion,
            Instant reviewCutoff,
            Instant dataWatermark,
            String configFingerprint,
            String filterSchemaVersion,
            String filtersFingerprint,
            Map<String, Object> appliedFilters,
            String metricCatalogVersion,
            int registeredMetricCount,
            String systemBatchVerdict,
            String effectiveBatchVerdict,
            long totalPopulation,
            long filteredPopulation,
            Instant generatedAt,
            Instant expiresAt,
            @JsonProperty("isCurrent") boolean current,
            List<MetricResult> metrics
    ) {

        public DashboardPayload {
            Objects.requireNonNull(runId, "runId");
            if (runDecisionVersion < 0
                    || totalPopulation < 0
                    || filteredPopulation < 0
                    || filteredPopulation > totalPopulation
                    || registeredMetricCount < 1) {
                throw new IllegalArgumentException(
                        "dashboard counters are invalid"
                );
            }
            Objects.requireNonNull(reviewCutoff, "reviewCutoff");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            hash(configFingerprint, "configFingerprint");
            filterSchemaVersion = code(
                    filterSchemaVersion,
                    "filterSchemaVersion",
                    80,
                    true
            );
            hash(filtersFingerprint, "filtersFingerprint");
            appliedFilters = Map.copyOf(
                    appliedFilters == null ? Map.of() : appliedFilters
            );
            metricCatalogVersion = code(
                    metricCatalogVersion,
                    "metricCatalogVersion",
                    80,
                    true
            );
            systemBatchVerdict = nullableCode(
                    systemBatchVerdict,
                    "systemBatchVerdict",
                    16,
                    true
            );
            effectiveBatchVerdict = nullableCode(
                    effectiveBatchVerdict,
                    "effectiveBatchVerdict",
                    16,
                    true
            );
            Objects.requireNonNull(generatedAt, "generatedAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            metrics = List.copyOf(metrics == null ? List.of() : metrics);
            if (metrics.size() != registeredMetricCount) {
                throw new IllegalArgumentException(
                        "dashboard metric union is incomplete"
                );
            }
        }

        public DashboardPayload withCurrent(boolean value) {
            return new DashboardPayload(
                    runId,
                    runDecisionVersion,
                    reviewCutoff,
                    dataWatermark,
                    configFingerprint,
                    filterSchemaVersion,
                    filtersFingerprint,
                    appliedFilters,
                    metricCatalogVersion,
                    registeredMetricCount,
                    systemBatchVerdict,
                    effectiveBatchVerdict,
                    totalPopulation,
                    filteredPopulation,
                    generatedAt,
                    expiresAt,
                    value,
                    metrics
            );
        }
    }

    public record DashboardResponse(
            String snapshotToken,
            @JsonIgnore String etag,
            @JsonUnwrapped DashboardPayload snapshot
    ) {

        public DashboardResponse {
            snapshotToken = bounded(
                    snapshotToken,
                    "snapshotToken",
                    256
            );
            etag = bounded(etag, "etag", 96);
            Objects.requireNonNull(snapshot, "snapshot");
        }
    }

    public record SnapshotSource(
            UUID projectId,
            UUID runId,
            RunStatus status,
            RunType runType,
            long decisionVersion,
            Instant completedAt,
            Instant reviewCutoff,
            Instant dataWatermark,
            String configFingerprint,
            String systemBatchVerdict,
            long totalPopulation
    ) {

        public SnapshotSource {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(runType, "runType");
            if (decisionVersion < 0 || totalPopulation < 0) {
                throw new IllegalArgumentException(
                        "snapshot source counters are invalid"
                );
            }
            Objects.requireNonNull(completedAt, "completedAt");
            Objects.requireNonNull(reviewCutoff, "reviewCutoff");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            hash(configFingerprint, "configFingerprint");
        }
    }

    public record SnapshotIdentity(
            UUID projectId,
            UUID runId,
            long decisionVersion,
            Instant reviewCutoff,
            Instant dataWatermark,
            String configFingerprint,
            String filterFingerprint,
            String metricCatalogVersion,
            String metricDefinitionVersion
    ) {

        public SnapshotIdentity {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            if (decisionVersion < 0) {
                throw new IllegalArgumentException(
                        "decisionVersion cannot be negative"
                );
            }
            Objects.requireNonNull(reviewCutoff, "reviewCutoff");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            hash(configFingerprint, "configFingerprint");
            hash(filterFingerprint, "filterFingerprint");
            metricCatalogVersion = code(
                    metricCatalogVersion,
                    "metricCatalogVersion",
                    80,
                    true
            );
            metricDefinitionVersion = code(
                    metricDefinitionVersion,
                    "metricDefinitionVersion",
                    80,
                    true
            );
        }

        public String canonicalIdentity() {
            return canonical(List.of(
                    projectId.toString(),
                    runId.toString(),
                    Long.toString(decisionVersion),
                    reviewCutoff.toString(),
                    dataWatermark.toString(),
                    configFingerprint,
                    filterFingerprint,
                    metricCatalogVersion,
                    metricDefinitionVersion
            ));
        }

        public String etag() {
            return "\"push-dashboard-"
                    + sha256(canonicalIdentity()).substring(0, 32)
                    + "\"";
        }
    }

    public record StoredSnapshot(
            UUID id,
            String tokenHash,
            SnapshotIdentity identity,
            String etag,
            DashboardPayload payload,
            Instant createdAt,
            Instant expiresAt,
            Instant databaseTime
    ) {

        public StoredSnapshot {
            Objects.requireNonNull(id, "id");
            hash(tokenHash, "tokenHash");
            Objects.requireNonNull(identity, "identity");
            etag = bounded(etag, "etag", 96);
            Objects.requireNonNull(payload, "payload");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            Objects.requireNonNull(databaseTime, "databaseTime");
        }

        public boolean expired() {
            return !expiresAt.isAfter(databaseTime);
        }
    }

    public record SnapshotDraft(
            UUID id,
            String tokenHash,
            SnapshotIdentity identity,
            String etag,
            DashboardPayload payload,
            Instant createdAt,
            Instant expiresAt
    ) {

        public SnapshotDraft {
            Objects.requireNonNull(id, "id");
            hash(tokenHash, "tokenHash");
            Objects.requireNonNull(identity, "identity");
            etag = bounded(etag, "etag", 96);
            Objects.requireNonNull(payload, "payload");
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    public record SnapshotTokenRecord(
            String tokenHash,
            SnapshotIdentity identity,
            PushEvaluationFilter filter,
            long filteredPopulation,
            Instant createdAt,
            Instant expiresAt,
            Instant databaseTime
    ) {

        public SnapshotTokenRecord {
            hash(tokenHash, "tokenHash");
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(filter, "filter");
            if (!identity.filterFingerprint().equals(
                    filter.fingerprint()
            )) {
                throw new IllegalArgumentException(
                        "snapshot token filter fingerprint mismatch"
                );
            }
            if (filteredPopulation < 0) {
                throw new IllegalArgumentException(
                        "filteredPopulation cannot be negative"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(expiresAt, "expiresAt");
            Objects.requireNonNull(databaseTime, "databaseTime");
        }

        public boolean expired() {
            return !expiresAt.isAfter(databaseTime);
        }
    }

    public record SnapshotSelection(
            UUID projectId,
            UUID runId,
            long decisionVersion,
            Instant reviewCutoff,
            Instant dataWatermark,
            String configFingerprint,
            PushEvaluationFilter filter,
            String filterFingerprint,
            String tokenHashReference,
            long filteredPopulation,
            boolean current
    ) {

        public SnapshotSelection {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            if (decisionVersion < 0) {
                throw new IllegalArgumentException(
                        "decisionVersion cannot be negative"
                );
            }
            Objects.requireNonNull(reviewCutoff, "reviewCutoff");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            hash(configFingerprint, "configFingerprint");
            Objects.requireNonNull(filter, "filter");
            hash(filterFingerprint, "filterFingerprint");
            hash(tokenHashReference, "tokenHashReference");
            if (filteredPopulation < 0) {
                throw new IllegalArgumentException(
                        "filteredPopulation cannot be negative"
                );
            }
        }

        public SnapshotSelection(
                UUID projectId,
                UUID runId,
                long decisionVersion,
                Instant reviewCutoff,
                Instant dataWatermark,
                String configFingerprint,
                PushEvaluationFilter filter,
                String filterFingerprint,
                String tokenHashReference,
                boolean current
        ) {
            this(
                    projectId,
                    runId,
                    decisionVersion,
                    reviewCutoff,
                    dataWatermark,
                    configFingerprint,
                    filter,
                    filterFingerprint,
                    tokenHashReference,
                    0,
                    current
            );
        }
    }

    public record SnapshotRowsPage(
            long runDecisionVersion,
            Instant reviewCutoff,
            Instant dataWatermark,
            String filtersFingerprint,
            Map<String, Object> appliedFilters,
            String snapshotTokenHashReference,
            boolean current,
            RowsPage rows
    ) {

        public SnapshotRowsPage {
            if (runDecisionVersion < 0) {
                throw new IllegalArgumentException(
                        "runDecisionVersion cannot be negative"
                );
            }
            Objects.requireNonNull(reviewCutoff, "reviewCutoff");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            hash(filtersFingerprint, "filtersFingerprint");
            appliedFilters = Map.copyOf(
                    appliedFilters == null ? Map.of() : appliedFilters
            );
            hash(
                    snapshotTokenHashReference,
                    "snapshotTokenHashReference"
            );
            Objects.requireNonNull(rows, "rows");
        }
    }

    public record AggregateFacts(
            long totalPopulation,
            long filteredPopulation,
            String systemBatchVerdict,
            String effectiveBatchVerdict,
            JsonNode facts
    ) {

        public AggregateFacts {
            if (totalPopulation < 0
                    || filteredPopulation < 0
                    || filteredPopulation > totalPopulation) {
                throw new IllegalArgumentException(
                        "aggregate populations are invalid"
                );
            }
            Objects.requireNonNull(facts, "facts");
        }
    }

    public record TrendPoint(
            UUID runId,
            Instant occurredAt,
            String comparabilityKey,
            String configFingerprint,
            String populationFingerprint,
            String segment,
            MetricResult metric
    ) {
    }

    public record TrendResponse(
            UUID projectId,
            String metricKey,
            Instant from,
            Instant to,
            List<TrendPoint> points
    ) {

        public TrendResponse {
            points = List.copyOf(points == null ? List.of() : points);
        }
    }

    public record MetricComparison(
            String metricKey,
            String comparabilityStatus,
            List<String> reasons,
            MetricResult baseline,
            MetricResult candidate,
            BigDecimal delta
    ) {

        public MetricComparison {
            reasons = List.copyOf(reasons == null ? List.of() : reasons);
        }
    }

    public record CompareResponse(
            UUID projectId,
            UUID baselineRunId,
            UUID candidateRunId,
            String populationCompatibilityStatus,
            List<String> populationReasons,
            List<MetricComparison> metrics
    ) {

        public CompareResponse {
            populationReasons = List.copyOf(
                    populationReasons == null
                            ? List.of()
                            : populationReasons
            );
            metrics = List.copyOf(metrics == null ? List.of() : metrics);
        }
    }

    public static String sha256(String value) {
        return com.svedentsov.qa.pushquality.domain.metrics
                .PushMetricContractPolicy.sha256(value);
    }

    public static UUID stableSnapshotId(String tokenHash) {
        return com.svedentsov.qa.pushquality.domain.metrics
                .PushMetricContractPolicy.stableSnapshotId(tokenHash);
    }
}
