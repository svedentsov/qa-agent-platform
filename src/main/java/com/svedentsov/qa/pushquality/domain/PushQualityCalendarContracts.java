package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server-owned read contracts for the Push Quality audit calendar.
 */
public final class PushQualityCalendarContracts {

    public static final String CONTRACT_VERSION =
        "push-quality-calendar-v1";
    public static final String ANOMALY_POLICY_VERSION =
        "push-quality-calendar-anomaly-v1";
    public static final Set<Integer> ALLOWED_WINDOWS = Set.of(7, 30, 90);

    private PushQualityCalendarContracts() {
    }

    public enum RunScope {
        BATCH,
        ALL,
        CORRECTIONS
    }

    public enum CalendarMetric {
        OVERALL_SCORE(
            "overall-score",
            "Итоговая оценка",
            "SCORE",
            "HIGHER_IS_BETTER",
            2
        ),
        REVIEW_BLOCK_RATE(
            "review-block-rate",
            "REVIEW / BLOCK",
            "PERCENT",
            "LOWER_IS_BETTER",
            1
        ),
        NEAR_DUPLICATE_RATE(
            "near-duplicate-rate",
            "Близкие дубликаты",
            "PERCENT",
            "LOWER_IS_BETTER",
            1
        ),
        EXECUTION_COMPLETENESS(
            "execution-completeness",
            "Полнота выполнения",
            "PERCENT",
            "HIGHER_IS_BETTER",
            1
        );

        private final String id;
        private final String label;
        private final String unit;
        private final String direction;
        private final int precision;

        CalendarMetric(
            String id,
            String label,
            String unit,
            String direction,
            int precision
        ) {
            this.id = id;
            this.label = label;
            this.unit = unit;
            this.direction = direction;
            this.precision = precision;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public String unit() {
            return unit;
        }

        public String direction() {
            return direction;
        }

        public int precision() {
            return precision;
        }

        public static CalendarMetric fromId(String value) {
            if (value == null || value.isBlank()) {
                return OVERALL_SCORE;
            }
            for (CalendarMetric metric : values()) {
                if (metric.id.equals(value)) {
                    return metric;
                }
            }
            throw new IllegalArgumentException(
                "Неподдерживаемая метрика календаря"
            );
        }
    }

    public record CalendarRequest(
        int windowDays,
        String timeZone,
        RunScope runScope,
        CalendarMetric metric
    ) {

        public CalendarRequest {
            if (!ALLOWED_WINDOWS.contains(windowDays)) {
                throw new IllegalArgumentException(
                    "windowDays должен быть одним из 7, 30, 90"
                );
            }
            timeZone = required(timeZone, "timeZone");
            runScope = Objects.requireNonNull(runScope, "runScope");
            metric = Objects.requireNonNull(metric, "metric");
        }
    }

    public record CalendarResponse(
        String schemaVersion,
        String anomalyPolicyVersion,
        String snapshotToken,
        UUID projectId,
        Instant generatedAt,
        Instant dataWatermark,
        Window window,
        AppliedFilters appliedFilters,
        MetricDefinition metricDefinition,
        List<Day> days,
        List<WeekdaySummary> weekdaySummary,
        List<Anomaly> anomalies,
        Counts counts,
        Capabilities capabilities,
        String completeness,
        List<String> completenessReasons
    ) {

        public CalendarResponse {
            schemaVersion = required(schemaVersion, "schemaVersion");
            anomalyPolicyVersion = required(
                anomalyPolicyVersion,
                "anomalyPolicyVersion"
            );
            snapshotToken = required(snapshotToken, "snapshotToken");
            projectId = Objects.requireNonNull(projectId, "projectId");
            generatedAt = Objects.requireNonNull(generatedAt, "generatedAt");
            dataWatermark = Objects.requireNonNull(
                dataWatermark,
                "dataWatermark"
            );
            window = Objects.requireNonNull(window, "window");
            appliedFilters = Objects.requireNonNull(
                appliedFilters,
                "appliedFilters"
            );
            metricDefinition = Objects.requireNonNull(
                metricDefinition,
                "metricDefinition"
            );
            days = List.copyOf(days == null ? List.of() : days);
            weekdaySummary = List.copyOf(
                weekdaySummary == null ? List.of() : weekdaySummary
            );
            anomalies = List.copyOf(
                anomalies == null ? List.of() : anomalies
            );
            counts = Objects.requireNonNull(counts, "counts");
            capabilities = Objects.requireNonNull(
                capabilities,
                "capabilities"
            );
            completeness = required(completeness, "completeness");
            completenessReasons = List.copyOf(
                completenessReasons == null
                    ? List.of()
                    : completenessReasons
            );
        }
    }

    public record Window(
        LocalDate from,
        LocalDate to,
        String timeZone,
        String weekStartsOn
    ) {

        public Window {
            from = Objects.requireNonNull(from, "from");
            to = Objects.requireNonNull(to, "to");
            if (from.isAfter(to)) {
                throw new IllegalArgumentException(
                    "calendar window must be ordered"
                );
            }
            timeZone = required(timeZone, "timeZone");
            weekStartsOn = required(weekStartsOn, "weekStartsOn");
        }
    }

    public record AppliedFilters(
        String runScope,
        String metric
    ) {

        public AppliedFilters {
            runScope = required(runScope, "runScope");
            metric = required(metric, "metric");
        }
    }

    public record MetricDefinition(
        String id,
        String label,
        String unit,
        String direction,
        int precision,
        String denominatorLabel,
        List<MetricBand> bands,
        BigDecimal regressionThreshold
    ) {

        public MetricDefinition {
            id = required(id, "id");
            label = required(label, "label");
            unit = required(unit, "unit");
            direction = required(direction, "direction");
            if (precision < 0 || precision > 4) {
                throw new IllegalArgumentException(
                    "calendar precision is invalid"
                );
            }
            denominatorLabel = required(
                denominatorLabel,
                "denominatorLabel"
            );
            bands = List.copyOf(bands == null ? List.of() : bands);
            regressionThreshold = Objects.requireNonNull(
                regressionThreshold,
                "regressionThreshold"
            );
        }
    }

    public record MetricBand(
        String id,
        BigDecimal fromInclusive,
        BigDecimal toExclusive,
        String label
    ) {

        public MetricBand {
            id = required(id, "id");
            label = required(label, "label");
        }
    }

    public record Day(
        LocalDate date,
        String cadenceState,
        int runCount,
        int completedRunCount,
        int activeRunCount,
        int failedRunCount,
        int segmentCount,
        UUID primaryRunId,
        MetricValue metric,
        List<Signal> signals,
        List<Run> runs
    ) {

        public Day {
            date = Objects.requireNonNull(date, "date");
            cadenceState = required(cadenceState, "cadenceState");
            nonNegative(runCount, "runCount");
            nonNegative(completedRunCount, "completedRunCount");
            nonNegative(activeRunCount, "activeRunCount");
            nonNegative(failedRunCount, "failedRunCount");
            nonNegative(segmentCount, "segmentCount");
            metric = Objects.requireNonNull(metric, "metric");
            signals = List.copyOf(signals == null ? List.of() : signals);
            runs = List.copyOf(runs == null ? List.of() : runs);
            if (runCount != runs.size()) {
                throw new IllegalArgumentException(
                    "day runCount must match runs"
                );
            }
        }
    }

    public record MetricValue(
        String status,
        BigDecimal value,
        Long numerator,
        Long denominator,
        String band,
        String reasonCode
    ) {

        public MetricValue {
            status = required(status, "status");
            band = required(band, "band");
            reasonCode = optional(reasonCode);
            if (numerator != null && numerator < 0
                || denominator != null && denominator < 0) {
                throw new IllegalArgumentException(
                    "metric counters must be non-negative"
                );
            }
        }

        public static MetricValue empty(String reasonCode) {
            return new MetricValue(
                "EMPTY",
                null,
                null,
                null,
                "missing",
                reasonCode
            );
        }
    }

    public record Signal(
        String code,
        String severity,
        String label,
        int count
    ) {

        public Signal {
            code = required(code, "code");
            severity = required(severity, "severity");
            label = required(label, "label");
            if (count < 1) {
                throw new IllegalArgumentException(
                    "signal count must be positive"
                );
            }
        }
    }

    public record Run(
        UUID runId,
        String sourceFilename,
        String status,
        String runType,
        Instant occurredAt,
        int totalRows,
        int processedRows,
        long completedChecks,
        long totalChecks,
        Double totalScore,
        String verdict,
        String segment,
        MetricValue metric,
        BigDecimal delta,
        String comparisonStatus,
        List<String> comparisonReasons,
        String resultUrl
    ) {

        public Run {
            runId = Objects.requireNonNull(runId, "runId");
            sourceFilename = optional(sourceFilename);
            status = required(status, "status");
            runType = required(runType, "runType");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            nonNegative(totalRows, "totalRows");
            nonNegative(processedRows, "processedRows");
            if (processedRows > totalRows
                || completedChecks < 0
                || totalChecks < 0
                || completedChecks > totalChecks) {
                throw new IllegalArgumentException(
                    "run counters are invalid"
                );
            }
            verdict = optional(verdict);
            segment = optional(segment);
            metric = Objects.requireNonNull(metric, "metric");
            comparisonStatus = required(
                comparisonStatus,
                "comparisonStatus"
            );
            comparisonReasons = List.copyOf(
                comparisonReasons == null
                    ? List.of()
                    : comparisonReasons
            );
            resultUrl = required(resultUrl, "resultUrl");
        }
    }

    public record WeekdaySummary(
        DayOfWeek dayOfWeek,
        int daysWithRuns,
        int runs,
        BigDecimal averageValue,
        int reviewDays,
        int blockDays,
        int coverageWarningDays
    ) {

        public WeekdaySummary {
            dayOfWeek = Objects.requireNonNull(dayOfWeek, "dayOfWeek");
            nonNegative(daysWithRuns, "daysWithRuns");
            nonNegative(runs, "runs");
            nonNegative(reviewDays, "reviewDays");
            nonNegative(blockDays, "blockDays");
            nonNegative(coverageWarningDays, "coverageWarningDays");
        }
    }

    public record Anomaly(
        LocalDate date,
        String code,
        String severity,
        String label,
        UUID runId,
        String segment,
        BigDecimal delta,
        int additionalReasons
    ) {

        public Anomaly {
            date = Objects.requireNonNull(date, "date");
            code = required(code, "code");
            severity = required(severity, "severity");
            label = required(label, "label");
            segment = optional(segment);
            nonNegative(additionalReasons, "additionalReasons");
        }
    }

    public record Counts(
        int runs,
        int daysWithRuns,
        int anomalyDays,
        int activeRuns
    ) {

        public Counts {
            nonNegative(runs, "runs");
            nonNegative(daysWithRuns, "daysWithRuns");
            nonNegative(anomalyDays, "anomalyDays");
            nonNegative(activeRuns, "activeRuns");
        }
    }

    public record Capabilities(
        boolean expectedCadence,
        boolean profileFilter,
        boolean formulaGroups,
        boolean uiMacroGroups,
        List<String> metrics
    ) {

        public Capabilities {
            metrics = List.copyOf(metrics == null ? List.of() : metrics);
        }
    }

    public record SeriesPoint(
        UUID runId,
        Instant occurredAt,
        String segment,
        String populationFingerprint,
        MetricValue metric
    ) {

        public SeriesPoint {
            runId = Objects.requireNonNull(runId, "runId");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            segment = optional(segment);
            populationFingerprint = optional(populationFingerprint);
            metric = Objects.requireNonNull(metric, "metric");
        }
    }

    public record Series(
        Map<UUID, SeriesPoint> points,
        MetricDefinition definition
    ) {

        public Series {
            points = Map.copyOf(points == null ? Map.of() : points);
            definition = Objects.requireNonNull(definition, "definition");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static void nonNegative(int value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(
                field + " must be non-negative"
            );
        }
    }
}
