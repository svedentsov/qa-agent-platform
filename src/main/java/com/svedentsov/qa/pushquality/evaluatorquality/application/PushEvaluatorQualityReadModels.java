package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** JSON read contracts kept transport-neutral and generated into TypeScript. */
public final class PushEvaluatorQualityReadModels {

    private PushEvaluatorQualityReadModels() {
    }

    public record Capabilities(
        boolean canViewOracleRows,
        boolean canCreateComparison,
        boolean canCancelOrRetry,
        boolean canDecide,
        boolean canOverride,
        boolean canPinBaseline,
        boolean canAnnotate,
        boolean canAdjudicate,
        boolean canCurateGolden,
        boolean earlyUiEnabled,
        boolean fixtureModeAllowed,
        boolean readModelEnabled,
        boolean commandsEnabled,
        boolean canonicalRoutesEnabled,
        List<String> reasonCodes
    ) {
        public Capabilities {
            reasonCodes = reasonCodes == null ? List.of()
                : List.copyOf(reasonCodes);
        }
    }

    public record VersionRef(
        UUID versionId,
        int version,
        String artifactDigest,
        String label
    ) {
    }

    public record PolicyRef(
        UUID policyVersionId,
        long version,
        String label,
        boolean published
    ) {
    }

    public record EvidenceRevision(
        String source,
        String oracleAuthorityModel,
        UUID revisionId,
        UUID manifestId,
        String populationFingerprint,
        String samplingFingerprint,
        String labelStatus,
        int labeledCount,
        int targetCount,
        int remainingCount,
        Double effectiveSampleSize
    ) {
    }

    public record Decision(
        String verdict,
        String rationale,
        String actor,
        Instant decidedAt,
        UUID eventId
    ) {
    }

    public record ComparisonSummary(
        UUID comparisonId,
        String type,
        String purpose,
        String status,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        VersionRef baseline,
        VersionRef candidate,
        UUID policyVersionId,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String recommendation,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        Decision humanDecision,
        Instant createdAt,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String contentHash,
        boolean projectionPending,
        long readModelVersion,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String failureCode
    ) {
    }

    public record MatrixColumn(
        UUID operationalRunId,
        String label,
        Instant startedAt,
        String status
    ) {
    }

    public record MatrixCell(
        UUID operationalRunId,
        String state,
        Double value,
        Double delta,
        boolean comparable,
        String technicalState,
        boolean blocker,
        String reasonCode,
        UUID evaluatorVersionId,
        int evaluatorVersion
    ) {
    }

    public record MatrixRow(
        String evaluatorCode,
        String evaluatorName,
        String familyCode,
        List<MatrixCell> cells,
        UUID latestComparisonId,
        String latestRecommendation,
        String latestHumanVerdict,
        int sortRank,
        int fleetRank,
        Double fdrAdjustedPValue
    ) {
        public MatrixRow {
            cells = cells == null ? List.of() : List.copyOf(cells);
        }
    }

    public record Matrix(
        String snapshotToken,
        Instant expiresAt,
        String etag,
        Instant asOf,
        long readModelVersion,
        String cohortHash,
        List<MatrixColumn> columns,
        List<MatrixRow> rows,
        String nextCursor,
        boolean hasMore,
        int totalRows,
        Capabilities capabilities
    ) {
        public Matrix {
            columns = columns == null ? List.of() : List.copyOf(columns);
            rows = rows == null ? List.of() : List.copyOf(rows);
        }
    }

    public record BaselineOption(
        String mode,
        String selectorId,
        VersionRef version,
        String label,
        boolean comparable,
        boolean approvalEligible,
        boolean replayRequired,
        String reasonCode
    ) {
    }

    public record OperationalPoint(
        String pointKind,
        Instant occurredAt,
        UUID operationalRunId,
        Double score,
        Double coverage,
        String technicalState,
        boolean comparable,
        String comparabilitySegmentId,
        String reasonCode,
        UUID evaluatorVersionId
    ) {
    }

    public record TruthPoint(
        String pointKind,
        Instant occurredAt,
        UUID comparisonId,
        String recommendation,
        List<MetricEstimate> metrics,
        List<EvidenceRevision> sourceRevisions,
        boolean comparable,
        String comparabilitySegmentId,
        Decision humanDecision
    ) {
        public TruthPoint {
            metrics = metrics == null ? List.of() : List.copyOf(metrics);
            sourceRevisions = sourceRevisions == null ? List.of()
                : List.copyOf(sourceRevisions);
        }
    }

    public record Detail(
        long readModelVersion,
        Instant asOf,
        String evaluatorCode,
        String evaluatorName,
        String familyCode,
        VersionRef currentVersion,
        VersionRef approvedVersion,
        VersionRef goldenVersion,
        List<Object> timeline,
        List<ComparisonSummary> comparisons,
        List<BaselineOption> baselineOptions,
        List<VersionRef> candidateOptions,
        List<PolicyRef> policyOptions,
        Capabilities capabilities
    ) {
        public Detail {
            timeline = timeline == null ? List.of() : List.copyOf(timeline);
            comparisons = comparisons == null ? List.of()
                : List.copyOf(comparisons);
            baselineOptions = baselineOptions == null ? List.of()
                : List.copyOf(baselineOptions);
            candidateOptions = candidateOptions == null ? List.of()
                : List.copyOf(candidateOptions);
            policyOptions = policyOptions == null ? List.of()
                : List.copyOf(policyOptions);
        }
    }

    public record MetricEstimate(
        String code,
        String status,
        Double value,
        Double numerator,
        Double denominator,
        Double lowerBound,
        Double upperBound,
        String unit,
        String reasonCode,
        Double effectiveSampleSize,
        Integer sampleSize,
        Double confidenceLevel,
        String ciMethod,
        Boolean weighted
    ) {
    }

    public record MetricDelta(
        String code,
        String status,
        Double value,
        Double lowerBound,
        Double upperBound,
        Double adjustedPValue,
        String reasonCode
    ) {
    }

    public record TechnicalGate(
        String code,
        String status,
        String label,
        Double value,
        Double threshold,
        String reasonCode
    ) {
    }

    public record ComparisonSlice(
        String source,
        EvidenceRevision revision,
        List<MetricEstimate> candidateMetrics,
        List<MetricEstimate> baselineMetrics,
        List<MetricDelta> deltas,
        List<TechnicalGate> technicalGates,
        boolean comparable,
        String comparabilityReasonCode
    ) {
        public ComparisonSlice {
            candidateMetrics = candidateMetrics == null ? List.of()
                : List.copyOf(candidateMetrics);
            baselineMetrics = baselineMetrics == null ? List.of()
                : List.copyOf(baselineMetrics);
            deltas = deltas == null ? List.of() : List.copyOf(deltas);
            technicalGates = technicalGates == null ? List.of()
                : List.copyOf(technicalGates);
        }
    }

    public record ComparisonOutcomeSummary(
        int totalCount,
        int matchedCount,
        int excludedCount,
        int regressedCount,
        int improvedCount,
        int unchangedCount,
        int missingCount,
        int errorCount,
        long durationMs,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        Double attributedCost,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String currency
    ) {
    }

    public record Comparison(
        long readModelVersion,
        Instant asOf,
        String evaluatorCode,
        String evaluatorName,
        ComparisonSummary summary,
        ComparisonOutcomeSummary outcomes,
        List<ComparisonSlice> evidence,
        Capabilities capabilities,
        List<String> reasonCodes,
        String costStatus,
        UUID policyVersionId,
        long policyVersion,
        String metricSnapshotHash
    ) {
        public Comparison {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
            reasonCodes = reasonCodes == null ? List.of()
                : List.copyOf(reasonCodes);
        }
    }

    public record ComparisonPage(
        List<ComparisonSummary> items,
        String nextCursor,
        boolean hasMore,
        long readModelVersion,
        long totalItems,
        Capabilities capabilities
    ) {
        public ComparisonPage {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    public sealed interface EvidenceItem permits FullEvidenceItem,
        RedactedEvidenceItem {
    }

    public record FullEvidenceItem(
        String evidenceKind,
        String itemId,
        String source,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID rowEvaluationId,
        String sourceRunHref,
        String evidenceHref,
        String transition,
        String classification,
        String inputPreview,
        String expected,
        String baselineOutput,
        String candidateOutput,
        String reason,
        double weight
    ) implements EvidenceItem {
    }

    public record RedactedEvidenceItem(
        String evidenceKind,
        String itemId,
        String source,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID rowEvaluationId,
        String sourceRunHref,
        String evidenceHref,
        String inputPreview,
        String candidateOutput,
        String reason
    ) implements EvidenceItem {
    }

    public record EvidenceItemPage(
        List<EvidenceItem> items,
        String nextCursor,
        boolean hasMore,
        long totalItems,
        Capabilities capabilities
    ) {
        public EvidenceItemPage {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }
}
