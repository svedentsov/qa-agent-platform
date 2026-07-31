package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Privacy-safe project operational dashboard contract.
 *
 * <p>The payload contains only bounded server-owned dimensions and aggregate
 * values. Run, row, user and content identifiers are deliberately absent from
 * observations.</p>
 */
public final class PushOperationalDashboardContracts {

    public static final String SCHEMA_VERSION =
            "push-project-operational-dashboard-v2";
    public static final String READ_MODEL_VERSION =
            "push-project-operational-snapshot-v2";
    public static final String ROLLUP_VERSION =
            "push-project-operational-rollup-v2";
    public static final int MAX_OBSERVATIONS = 5_000;

    private static final Pattern KEY =
            Pattern.compile("^[a-z][a-z0-9_]{0,79}$");
    private static final Pattern CATEGORY =
            Pattern.compile("^[A-Z0-9][A-Z0-9_./:+-]{0,79}$");
    private static final Pattern UNIT =
            Pattern.compile("^[a-zA-Z0-9_/%.-]{1,40}$");

    private PushOperationalDashboardContracts() {
    }

    public enum GroupKey {
        THROUGHPUT("Throughput"),
        UPLOAD_PREFLIGHT("Upload и preflight"),
        LATENCY("Latency"),
        FAILURES("Failures"),
        QUEUE("Queue"),
        LLM("LLM calls и cost"),
        CACHE("Cache behavior"),
        REVIEW_BLOCK("Manual review и block"),
        ROW_REEVALUATION("Individual re-evaluation"),
        CORRECTED_RUNS("Corrected runs"),
        DASHBOARD_HEALTH("Dashboard query health");

        private final String label;

        GroupKey(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum PointKind {
        KPI,
        PERCENTILE,
        TIME_SERIES,
        CATEGORY
    }

    public enum MetricStatus {
        AVAILABLE,
        PARTIAL,
        NOT_AVAILABLE,
        EMPTY
    }

    public record OperationalObservation(
            GroupKey groupKey,
            String metricKey,
            String label,
            PointKind kind,
            MetricStatus status,
            String unit,
            BigDecimal value,
            Long numerator,
            Long denominator,
            Instant bucketStart,
            String category,
            String reasonCode
    ) {

        public OperationalObservation {
            Objects.requireNonNull(groupKey, "groupKey");
            metricKey = key(metricKey, "metricKey");
            label = required(label, "label", 160);
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(status, "status");
            unit = normalizeUnit(unit);
            if (value != null && value.scale() > 9) {
                value = value.setScale(
                        9,
                        java.math.RoundingMode.HALF_UP
                );
            }
            if (numerator != null || denominator != null) {
                if (numerator == null
                        || denominator == null
                        || numerator < 0
                        || denominator < 0
                        || numerator > denominator) {
                    throw new IllegalArgumentException(
                            "numerator/denominator are invalid"
                    );
                }
            }
            if (kind == PointKind.TIME_SERIES) {
                Objects.requireNonNull(
                        bucketStart,
                        "bucketStart is required for TIME_SERIES"
                );
            } else if (bucketStart != null) {
                throw new IllegalArgumentException(
                        "bucketStart is allowed only for TIME_SERIES"
                );
            }
            if (kind == PointKind.CATEGORY
                    || kind == PointKind.PERCENTILE) {
                category = normalizeCategory(category);
            } else if (category != null) {
                throw new IllegalArgumentException(
                        "category is allowed only for CATEGORY/PERCENTILE"
                );
            }
            if (status == MetricStatus.AVAILABLE && value == null) {
                throw new IllegalArgumentException(
                        "AVAILABLE observation requires value"
                );
            }
            if (status != MetricStatus.AVAILABLE && value != null) {
                throw new IllegalArgumentException(
                        "Unavailable observation cannot contain value"
                );
            }
            if (status == MetricStatus.NOT_AVAILABLE) {
                reasonCode = reason(reasonCode);
            } else if (reasonCode != null) {
                reasonCode = reason(reasonCode);
            }
        }
    }

    public record OperationalGroup(
            GroupKey groupKey,
            String label,
            MetricStatus status,
            List<OperationalObservation> observations
    ) {

        public OperationalGroup {
            Objects.requireNonNull(groupKey, "groupKey");
            label = required(label, "label", 160);
            Objects.requireNonNull(status, "status");
            observations = List.copyOf(
                    observations == null ? List.of() : observations
            );
            if (observations.stream().anyMatch(observation ->
                    observation.groupKey() != groupKey)) {
                throw new IllegalArgumentException(
                        "Operational group contains a foreign observation"
                );
            }
        }
    }

    public record OperationalDashboardResponse(
            String schemaVersion,
            String operationalCatalogVersion,
            String rollupVersion,
            String readModelVersion,
            UUID projectId,
            Instant from,
            Instant to,
            Instant asOf,
            Instant generatedAt,
            int registeredGroupCount,
            int presentedGroupCount,
            List<OperationalGroup> groups
    ) {

        public OperationalDashboardResponse {
            schemaVersion = required(
                    schemaVersion,
                    "schemaVersion",
                    80
            );
            operationalCatalogVersion = required(
                    operationalCatalogVersion,
                    "operationalCatalogVersion",
                    80
            );
            rollupVersion = required(
                    rollupVersion,
                    "rollupVersion",
                    80
            );
            readModelVersion = required(
                    readModelVersion,
                    "readModelVersion",
                    80
            );
            if (!READ_MODEL_VERSION.equals(readModelVersion)) {
                throw new IllegalArgumentException(
                        "Operational dashboard read model is unsupported"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(asOf, "asOf");
            Objects.requireNonNull(generatedAt, "generatedAt");
            if (!from.isBefore(to)
                    || asOf.isBefore(from)
                    || !generatedAt.equals(asOf)) {
                throw new IllegalArgumentException(
                        "Operational dashboard window is invalid"
                );
            }
            groups = List.copyOf(groups == null ? List.of() : groups);
            if (registeredGroupCount != GroupKey.values().length
                    || presentedGroupCount != groups.size()
                    || groups.size() != GroupKey.values().length) {
                throw new IllegalArgumentException(
                        "Operational dashboard group coverage is incomplete"
                );
            }
            if (groups.stream().map(OperationalGroup::groupKey)
                    .distinct().count() != GroupKey.values().length) {
                throw new IllegalArgumentException(
                        "Operational dashboard groups are duplicated"
                );
            }
        }
    }

    private static String key(String value, String field) {
        String normalized = required(value, field, 80);
        if (!KEY.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String normalizeCategory(String value) {
        String normalized = required(value, "category", 80);
        if (!CATEGORY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("category is invalid");
        }
        return normalized;
    }

    private static String normalizeUnit(String value) {
        String normalized = required(value, "unit", 40);
        if (!UNIT.matcher(normalized).matches()) {
            throw new IllegalArgumentException("unit is invalid");
        }
        return normalized;
    }

    private static String reason(String value) {
        String normalized = required(value, "reasonCode", 80);
        if (!CATEGORY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("reasonCode is invalid");
        }
        return normalized;
    }

    private static String required(
            String value,
            String field,
            int maxLength
    ) {
        if (value == null
                || value.isBlank()
                || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.trim();
    }
}
