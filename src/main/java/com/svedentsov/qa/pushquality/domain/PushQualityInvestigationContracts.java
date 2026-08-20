package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Privacy-safe, server-owned read contracts for the quality investigation
 * workspace. Aggregate responses deliberately contain no source text,
 * evaluator reasons, prompts, provider payloads or evidence excerpts.
 */
public final class PushQualityInvestigationContracts {

    public static final String CONTRACT_VERSION =
        "push-quality-investigation-v1";
    public static final String ANOMALY_POLICY_VERSION =
        "push-quality-investigation-anomaly-v1";
    public static final String AFFECTED_POLICY_VERSION =
        "push-quality-investigation-affected-v1";
    public static final Set<Integer> ALLOWED_WINDOWS = Set.of(7, 30, 90);

    private PushQualityInvestigationContracts() {
    }

    public enum RunScope {
        BATCH,
        ALL,
        CORRECTIONS
    }

    public enum BaselineMode {
        PREVIOUS_COMPATIBLE,
        EXPLICIT
    }

    public enum Hierarchy {
        MACRO,
        FORMULA
    }

    public enum Metric {
        DELTA,
        SCORE,
        COVERAGE,
        STATE
    }

    public enum AffectedRowsSort {
        ATTENTION_FIRST,
        ROW_NUMBER_ASC
    }

    public record InvestigationRequest(
        int windowDays,
        RunScope runScope,
        UUID candidateRunId,
        BaselineMode baselineMode,
        UUID baselineRunId,
        Hierarchy hierarchy,
        Metric metric
    ) {

        public InvestigationRequest {
            if (!ALLOWED_WINDOWS.contains(windowDays)) {
                throw new IllegalArgumentException(
                    "windowDays должен быть одним из 7, 30, 90"
                );
            }
            runScope = Objects.requireNonNull(runScope, "runScope");
            baselineMode = Objects.requireNonNull(
                baselineMode,
                "baselineMode"
            );
            hierarchy = Objects.requireNonNull(hierarchy, "hierarchy");
            metric = Objects.requireNonNull(metric, "metric");
            if (baselineMode == BaselineMode.EXPLICIT
                && baselineRunId == null) {
                throw new IllegalArgumentException(
                    "baselineRunId обязателен для explicit baseline"
                );
            }
            if (candidateRunId != null
                && candidateRunId.equals(baselineRunId)) {
                throw new IllegalArgumentException(
                    "candidate и baseline должны быть разными запусками"
                );
            }
        }
    }

    public record InvestigationResponse(
        String contractVersion,
        String anomalyPolicyVersion,
        Snapshot snapshot,
        Capabilities capabilities,
        Selection selection,
        List<SummaryFact> summaryFacts,
        List<RunItem> runs,
        List<Segment> segments,
        List<HierarchyRow> hierarchyRows,
        List<Anomaly> anomalies,
        Legends legends
    ) {

        public InvestigationResponse {
            contractVersion = required(contractVersion, "contractVersion");
            anomalyPolicyVersion = required(
                anomalyPolicyVersion,
                "anomalyPolicyVersion"
            );
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            capabilities = Objects.requireNonNull(
                capabilities,
                "capabilities"
            );
            selection = Objects.requireNonNull(selection, "selection");
            summaryFacts = copy(summaryFacts);
            runs = copy(runs);
            segments = copy(segments);
            hierarchyRows = copy(hierarchyRows);
            anomalies = copy(anomalies);
            legends = Objects.requireNonNull(legends, "legends");
        }
    }

    public record Snapshot(
        String token,
        Instant generatedAt,
        Instant dataWatermark,
        Instant expiresAt,
        boolean isCurrent
    ) {

        public Snapshot {
            token = sha256(token, "snapshot token");
            generatedAt = Objects.requireNonNull(generatedAt, "generatedAt");
            dataWatermark = Objects.requireNonNull(
                dataWatermark,
                "dataWatermark"
            );
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(generatedAt)) {
                throw new IllegalArgumentException(
                    "snapshot expiry must be after generation"
                );
            }
        }
    }

    public record Capabilities(
        boolean export,
        boolean sourcePreview,
        boolean explicitBaseline,
        boolean profileFilter,
        boolean modelFilter,
        boolean formulaGroups,
        boolean uiMacroGroups
    ) {
    }

    public record Selection(
        int windowDays,
        Instant from,
        Instant to,
        String runScope,
        String baselineMode,
        String hierarchy,
        String metric,
        UUID candidateRunId,
        UUID baselineRunId,
        String populationCompatibilityStatus,
        String populationCompatibilityReason
    ) {

        public Selection {
            if (!ALLOWED_WINDOWS.contains(windowDays)) {
                throw new IllegalArgumentException("invalid selection window");
            }
            from = Objects.requireNonNull(from, "from");
            to = Objects.requireNonNull(to, "to");
            if (from.isAfter(to)) {
                throw new IllegalArgumentException(
                    "selection window must be ordered"
                );
            }
            runScope = required(runScope, "runScope");
            baselineMode = required(baselineMode, "baselineMode");
            hierarchy = required(hierarchy, "hierarchy");
            metric = required(metric, "metric");
            populationCompatibilityStatus = required(
                populationCompatibilityStatus,
                "populationCompatibilityStatus"
            );
            populationCompatibilityReason = optional(
                populationCompatibilityReason
            );
        }
    }

    public record SummaryFact(
        String code,
        String severity,
        UUID runId,
        UUID baselineRunId,
        String nodeId,
        Map<String, String> parameters
    ) {

        public SummaryFact {
            code = required(code, "summary fact code");
            severity = required(severity, "summary fact severity");
            nodeId = optional(nodeId);
            parameters = Map.copyOf(
                parameters == null ? Map.of() : parameters
            );
        }
    }

    public record RunItem(
        UUID runId,
        String shortLabel,
        Instant occurredAt,
        Instant completedAt,
        String sourceFilename,
        String sourceState,
        String runType,
        String status,
        String systemBatchVerdict,
        String effectiveBatchVerdict,
        MetricValue score,
        CounterMetric formulaCoverage,
        CounterMetric executionCompleteness,
        String configFingerprint,
        String populationFingerprint,
        String segmentId,
        UUID profileId,
        Integer profileVersion,
        UUID baselineRunId,
        String populationCompatibilityStatus,
        String populationCompatibilityReason,
        String resultUrl
    ) {

        public RunItem {
            runId = Objects.requireNonNull(runId, "runId");
            shortLabel = required(shortLabel, "shortLabel");
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            sourceFilename = optional(sourceFilename);
            sourceState = required(sourceState, "sourceState");
            runType = required(runType, "runType");
            status = required(status, "status");
            systemBatchVerdict = optional(systemBatchVerdict);
            effectiveBatchVerdict = optional(effectiveBatchVerdict);
            score = Objects.requireNonNull(score, "score");
            formulaCoverage = Objects.requireNonNull(
                formulaCoverage,
                "formulaCoverage"
            );
            executionCompleteness = Objects.requireNonNull(
                executionCompleteness,
                "executionCompleteness"
            );
            configFingerprint = optionalHash(
                configFingerprint,
                "configFingerprint"
            );
            populationFingerprint = optionalHash(
                populationFingerprint,
                "populationFingerprint"
            );
            segmentId = required(segmentId, "segmentId");
            if (profileVersion != null && profileVersion < 1) {
                throw new IllegalArgumentException(
                    "profileVersion must be positive"
                );
            }
            populationCompatibilityStatus = required(
                populationCompatibilityStatus,
                "populationCompatibilityStatus"
            );
            populationCompatibilityReason = optional(
                populationCompatibilityReason
            );
            resultUrl = required(resultUrl, "resultUrl");
        }
    }

    public record MetricValue(String status, BigDecimal value) {

        public MetricValue {
            status = required(status, "metric status");
            score(value, "metric value");
        }
    }

    public record CounterMetric(
        String status,
        long numerator,
        long denominator,
        BigDecimal percent,
        String denominatorCode
    ) {

        public CounterMetric {
            status = required(status, "counter status");
            if (numerator < 0 || denominator < 0 || numerator > denominator) {
                throw new IllegalArgumentException(
                    "counter metric values are inconsistent"
                );
            }
            score(percent, "counter percent");
            denominatorCode = required(
                denominatorCode,
                "denominatorCode"
            );
        }
    }

    public record Segment(
        String segmentId,
        List<UUID> runIds,
        String reasonCode
    ) {

        public Segment {
            segmentId = required(segmentId, "segmentId");
            runIds = copy(runIds);
            reasonCode = required(reasonCode, "reasonCode");
        }
    }

    public record HierarchyRow(
        String nodeId,
        String nodeType,
        String parentNodeId,
        String code,
        String name,
        int depth,
        boolean hasChildren,
        List<Cell> cells
    ) {

        public HierarchyRow {
            nodeId = required(nodeId, "nodeId");
            nodeType = required(nodeType, "nodeType");
            parentNodeId = optional(parentNodeId);
            code = required(code, "code");
            name = required(name, "name");
            if (depth < 0 || depth > 2) {
                throw new IllegalArgumentException("invalid hierarchy depth");
            }
            cells = copy(cells);
        }
    }

    public record Cell(
        UUID runId,
        String metricStatus,
        BigDecimal score,
        BigDecimal delta,
        String populationCompatibilityStatus,
        String metricComparabilityStatus,
        long coverageNumerator,
        long coverageDenominator,
        String coverageCode,
        String executionStatus,
        String systemVerdict,
        String effectiveVerdict,
        String frozenVersion,
        Long affectedRowCount,
        List<String> anomalyIds,
        String selectionId
    ) {

        public Cell {
            runId = Objects.requireNonNull(runId, "runId");
            metricStatus = required(metricStatus, "metricStatus");
            PushQualityInvestigationContracts.score(score, "cell score");
            populationCompatibilityStatus = required(
                populationCompatibilityStatus,
                "populationCompatibilityStatus"
            );
            metricComparabilityStatus = required(
                metricComparabilityStatus,
                "metricComparabilityStatus"
            );
            if (coverageNumerator < 0
                || coverageDenominator < 0
                || coverageNumerator > coverageDenominator) {
                throw new IllegalArgumentException(
                    "cell coverage is inconsistent"
                );
            }
            coverageCode = required(coverageCode, "coverageCode");
            executionStatus = required(executionStatus, "executionStatus");
            systemVerdict = optional(systemVerdict);
            effectiveVerdict = optional(effectiveVerdict);
            frozenVersion = optional(frozenVersion);
            if (affectedRowCount != null && affectedRowCount < 0) {
                throw new IllegalArgumentException(
                    "affectedRowCount must be non-negative"
                );
            }
            anomalyIds = copy(anomalyIds);
            selectionId = required(selectionId, "selectionId");
        }
    }

    public record Anomaly(
        String anomalyId,
        String type,
        String severity,
        int rank,
        String rankReasonCode,
        String titleCode,
        Map<String, String> parameters,
        UUID runId,
        UUID baselineRunId,
        String nodeId,
        String evaluatorCode,
        String metric,
        BigDecimal value,
        BigDecimal delta,
        Long denominator,
        String populationCompatibilityStatus,
        String metricComparabilityStatus,
        Long affectedRowCount,
        String selectionId,
        String navigationTarget
    ) {

        public Anomaly {
            anomalyId = required(anomalyId, "anomalyId");
            type = required(type, "anomaly type");
            severity = required(severity, "anomaly severity");
            if (rank < 1) {
                throw new IllegalArgumentException("anomaly rank is invalid");
            }
            rankReasonCode = required(rankReasonCode, "rankReasonCode");
            titleCode = required(titleCode, "titleCode");
            parameters = Map.copyOf(
                parameters == null ? Map.of() : parameters
            );
            runId = Objects.requireNonNull(runId, "runId");
            nodeId = optional(nodeId);
            evaluatorCode = optional(evaluatorCode);
            metric = optional(metric);
            if (denominator != null && denominator < 0
                || affectedRowCount != null && affectedRowCount < 0) {
                throw new IllegalArgumentException(
                    "anomaly counters must be non-negative"
                );
            }
            populationCompatibilityStatus = required(
                populationCompatibilityStatus,
                "populationCompatibilityStatus"
            );
            metricComparabilityStatus = required(
                metricComparabilityStatus,
                "metricComparabilityStatus"
            );
            selectionId = optional(selectionId);
            navigationTarget = required(
                navigationTarget,
                "navigationTarget"
            );
        }
    }

    public record Legends(
        List<String> metricStatuses,
        List<String> comparisonStatuses,
        List<String> anomalyTypes
    ) {

        public Legends {
            metricStatuses = copy(metricStatuses);
            comparisonStatuses = copy(comparisonStatuses);
            anomalyTypes = copy(anomalyTypes);
        }
    }

    public record AffectedRowsResponse(
        String contractVersion,
        String snapshotToken,
        AffectedSelection selection,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<AffectedRow> items
    ) {

        public AffectedRowsResponse {
            contractVersion = required(contractVersion, "contractVersion");
            snapshotToken = sha256(snapshotToken, "snapshotToken");
            selection = Objects.requireNonNull(selection, "selection");
            if (page < 0 || size < 1 || size > 100 || totalItems < 0) {
                throw new IllegalArgumentException(
                    "affected rows page metadata is invalid"
                );
            }
            long expectedPages = totalItems / size
                + (totalItems % size == 0 ? 0 : 1);
            if (totalPages != expectedPages) {
                throw new IllegalArgumentException(
                    "affected rows totalPages is inconsistent"
                );
            }
            items = copy(items);
            if (items.size() > size || items.size() > totalItems) {
                throw new IllegalArgumentException(
                    "affected rows item count is invalid"
                );
            }
        }
    }

    public record AffectedSelection(
        String selectionId,
        UUID runId,
        String nodeId,
        String nodeType,
        List<String> evaluatorCodes,
        String policyCode
    ) {

        public AffectedSelection {
            selectionId = required(selectionId, "selectionId");
            runId = Objects.requireNonNull(runId, "runId");
            nodeId = required(nodeId, "nodeId");
            nodeType = required(nodeType, "nodeType");
            evaluatorCodes = copy(evaluatorCodes);
            if (evaluatorCodes.isEmpty()) {
                throw new IllegalArgumentException(
                    "affected selection requires evaluator codes"
                );
            }
            policyCode = required(policyCode, "policyCode");
        }
    }

    public record AffectedRow(
        UUID rowId,
        int rowNumber,
        UUID rowEvaluationId,
        String systemVerdict,
        String effectiveVerdict,
        String sourceState,
        String contentVisibility,
        boolean sourcePreviewAllowed,
        String sourcePreview,
        List<AffectedResult> results
    ) {

        public AffectedRow {
            rowId = Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber is invalid");
            }
            systemVerdict = optional(systemVerdict);
            effectiveVerdict = optional(effectiveVerdict);
            sourceState = required(sourceState, "sourceState");
            contentVisibility = required(
                contentVisibility,
                "contentVisibility"
            );
            sourcePreview = optional(sourcePreview);
            if (!sourcePreviewAllowed && sourcePreview != null) {
                throw new IllegalArgumentException(
                    "source preview cannot be exposed without capability"
                );
            }
            results = copy(results);
            if (results.isEmpty()) {
                throw new IllegalArgumentException(
                    "affected row requires at least one result"
                );
            }
        }
    }

    public record AffectedResult(
        String evaluatorCode,
        UUID rowEvaluationId,
        String status,
        BigDecimal score,
        String reasonSummary,
        boolean hasEvidence,
        int rank,
        String rowDetailUrl
    ) {

        public AffectedResult {
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            status = required(status, "result status");
            PushQualityInvestigationContracts.score(score, "result score");
            reasonSummary = optional(reasonSummary);
            if (rank < 1) {
                throw new IllegalArgumentException("result rank is invalid");
            }
            rowDetailUrl = optional(rowDetailUrl);
            if (rowEvaluationId == null
                && (hasEvidence || rowDetailUrl != null)) {
                throw new IllegalArgumentException(
                    "evidence link requires rowEvaluationId"
                );
            }
        }
    }

    private static <T> List<T> copy(List<T> value) {
        return List.copyOf(value == null ? List.of() : value);
    }

    private static String required(String value, String field) {
        String normalized = optional(value);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static String optional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > 4_000) {
            throw new IllegalArgumentException("text value is too long");
        }
        return normalized;
    }

    private static String sha256(String value, String field) {
        String normalized = required(value, field);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
    }

    private static String optionalHash(String value, String field) {
        return value == null || value.isBlank() ? null : sha256(value, field);
    }

    private static void score(BigDecimal value, String field) {
        if (value != null
            && (value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException(field + " is out of range");
        }
    }
}
