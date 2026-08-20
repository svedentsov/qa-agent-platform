package com.svedentsov.qa.pushquality.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Server-owned read contracts for evaluator problem associations.
 */
public final class PushProblemAssociationContracts {

    public static final String CONTRACT_VERSION =
        "push-evaluator-problem-associations-v1";
    public static final String POLICY_VERSION =
        "push-evaluator-problem-signal-v1";
    public static final String SCORE_SCALE_VERSION =
        "push-score-0-100-v1";
    public static final BigDecimal DEFAULT_PROBLEM_THRESHOLD =
        BigDecimal.valueOf(95);
    public static final int DEFAULT_WINDOW_DAYS = 90;
    public static final int DEFAULT_MINIMUM_SUPPORT_ROWS = 10;
    public static final int DEFAULT_MINIMUM_SUPPORT_RUNS = 3;
    public static final int MAXIMUM_SUPPORT_ROWS = 100_000;
    public static final int MAXIMUM_SUPPORT_RUNS = 10_000;
    public static final Set<String> DEFAULT_RUN_TYPES = Set.of(
        "INITIAL",
        "FULL_RESCORE"
    );
    public static final Set<String> ALLOWED_RUN_TYPES = Set.of(
        "INITIAL",
        "FULL_RESCORE"
    );
    public static final Set<String> ALLOWED_ROW_VERDICTS = Set.of(
        "PASS",
        "REVIEW",
        "BLOCK"
    );

    private PushProblemAssociationContracts() {
    }

    public record AssociationRequest(
        Instant from,
        Instant to,
        String segmentId,
        UUID profileId,
        String source,
        Set<String> runTypes,
        Set<String> rowVerdicts,
        int minimumSupportRows,
        int minimumSupportRuns,
        boolean includeLowSupport
    ) {

        public AssociationRequest {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            if (from.isAfter(to)) {
                throw new IllegalArgumentException(
                    "association period must be ordered"
                );
            }
            segmentId = optional(segmentId, 160, "segmentId");
            source = optional(source, 500, "source");
            runTypes = normalizedSet(runTypes, ALLOWED_RUN_TYPES, "runTypes");
            if (runTypes.isEmpty()) {
                runTypes = DEFAULT_RUN_TYPES;
            }
            rowVerdicts = normalizedSet(
                rowVerdicts,
                ALLOWED_ROW_VERDICTS,
                "rowVerdicts"
            );
            if (minimumSupportRows < 1
                || minimumSupportRows > MAXIMUM_SUPPORT_ROWS) {
                throw new IllegalArgumentException(
                    "minimumSupportRows must be within 1.."
                        + MAXIMUM_SUPPORT_ROWS
                );
            }
            if (minimumSupportRuns < 1
                || minimumSupportRuns > MAXIMUM_SUPPORT_RUNS) {
                throw new IllegalArgumentException(
                    "minimumSupportRuns must be within 1.."
                        + MAXIMUM_SUPPORT_RUNS
                );
            }
        }
    }

    public record RunCandidate(
        UUID runId,
        UUID profileId,
        String profileName,
        int profileVersion,
        String runType,
        String source,
        Instant completedAt,
        Instant updatedAt,
        String configurationFingerprint
    ) {

        public RunCandidate {
            Objects.requireNonNull(runId, "runId");
            profileName = blankTo(profileName, "Без профиля");
            runType = required(runType, "runType");
            source = blankTo(source, "unknown");
            Objects.requireNonNull(completedAt, "completedAt");
            Objects.requireNonNull(updatedAt, "updatedAt");
            configurationFingerprint = optional(
                configurationFingerprint,
                128,
                "configurationFingerprint"
            );
        }

        public String segmentId() {
            if (configurationFingerprint == null) {
                return "unknown-" + runId;
            }
            return "segment-" + configurationFingerprint.substring(
                0,
                Math.min(16, configurationFingerprint.length())
            );
        }
    }

    public record AggregateFacts(
        long rowObservations,
        long observedResults,
        long eligibleResults,
        long expectedResults,
        int evaluatorCount,
        boolean compatibleBindings,
        List<EvaluatorFacts> evaluators,
        List<PairFacts> pairs
    ) {

        public AggregateFacts {
            nonNegative(rowObservations, "rowObservations");
            nonNegative(observedResults, "observedResults");
            nonNegative(eligibleResults, "eligibleResults");
            nonNegative(expectedResults, "expectedResults");
            if (evaluatorCount < 0) {
                throw new IllegalArgumentException(
                    "evaluatorCount cannot be negative"
                );
            }
            evaluators = List.copyOf(evaluators == null ? List.of() : evaluators);
            pairs = List.copyOf(pairs == null ? List.of() : pairs);
        }
    }

    public record EvaluatorFacts(
        int ordinal,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        int evaluatorVersion,
        String evaluatorFingerprint,
        String familyCode,
        String scoreGroupId,
        long eligibleRows,
        long problemRows
    ) {

        public EvaluatorFacts {
            if (ordinal < 0 || evaluatorVersion < 0) {
                throw new IllegalArgumentException(
                    "evaluator ordinal and version cannot be negative"
                );
            }
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            evaluatorName = blankTo(evaluatorName, evaluatorCode);
            evaluatorDescription = optional(
                evaluatorDescription,
                4000,
                "evaluatorDescription"
            );
            evaluatorFingerprint = required(
                evaluatorFingerprint,
                "evaluatorFingerprint"
            );
            familyCode = blankTo(familyCode, "OTHER");
            scoreGroupId = blankTo(scoreGroupId, "UNGROUPED");
            nonNegative(eligibleRows, "eligibleRows");
            nonNegative(problemRows, "problemRows");
            if (problemRows > eligibleRows) {
                throw new IllegalArgumentException(
                    "problemRows cannot exceed eligibleRows"
                );
            }
        }
    }

    public record PairFacts(
        int leftOrdinal,
        int rightOrdinal,
        long eligibleRows,
        long leftProblemRows,
        long rightProblemRows,
        long coAffectedRows,
        long unionProblemRows,
        int supportRuns,
        Instant latestOccurrenceAt
    ) {

        public PairFacts {
            if (leftOrdinal < 0 || rightOrdinal <= leftOrdinal) {
                throw new IllegalArgumentException(
                    "pair ordinals must form a canonical upper triangle"
                );
            }
            nonNegative(eligibleRows, "eligibleRows");
            nonNegative(leftProblemRows, "leftProblemRows");
            nonNegative(rightProblemRows, "rightProblemRows");
            nonNegative(coAffectedRows, "coAffectedRows");
            nonNegative(unionProblemRows, "unionProblemRows");
            if (supportRuns < 0) {
                throw new IllegalArgumentException(
                    "supportRuns cannot be negative"
                );
            }
            if (leftProblemRows > eligibleRows
                || rightProblemRows > eligibleRows
                || coAffectedRows > leftProblemRows
                || coAffectedRows > rightProblemRows
                || unionProblemRows > eligibleRows) {
                throw new IllegalArgumentException(
                    "pair counts do not share one eligible denominator"
                );
            }
        }
    }

    public record Snapshot(
        String token,
        Instant generatedAt,
        Instant dataWatermark,
        Instant expiresAt
    ) {

        public Snapshot {
            token = required(token, "token");
            Objects.requireNonNull(generatedAt, "generatedAt");
            Objects.requireNonNull(dataWatermark, "dataWatermark");
            Objects.requireNonNull(expiresAt, "expiresAt");
        }
    }

    public record Selection(
        Instant from,
        Instant to,
        String segmentId,
        UUID profileId,
        String source,
        List<String> runTypes,
        List<String> rowVerdicts,
        int minimumSupportRows,
        int minimumSupportRuns,
        boolean includeLowSupport
    ) {

        public Selection {
            runTypes = List.copyOf(runTypes == null ? List.of() : runTypes);
            rowVerdicts = List.copyOf(
                rowVerdicts == null ? List.of() : rowVerdicts
            );
        }
    }

    public record Population(
        int foundRuns,
        int includedRuns,
        int excludedRuns,
        long rowObservations,
        long observedResults,
        long eligibleResults,
        long expectedResults,
        int evaluatorCount
    ) {
    }

    public record Comparability(
        String status,
        String segmentId,
        String configurationFingerprint,
        Map<String, Long> excludedRunReasonCounts
    ) {

        public Comparability {
            excludedRunReasonCounts = Map.copyOf(
                excludedRunReasonCounts == null
                    ? Map.of()
                    : excludedRunReasonCounts
            );
        }
    }

    public record ProblemPolicy(
        String version,
        String mode,
        BigDecimal scoreBelow,
        String thresholdSource,
        String rowVerdictUsage,
        String unscoredTreatment
    ) {
    }

    public record MetricScale(
        String type,
        List<BigDecimal> boundaries
    ) {

        public MetricScale {
            boundaries = List.copyOf(
                boundaries == null ? List.of() : boundaries
            );
        }
    }

    public record Scales(
        MetricScale jaccard,
        MetricScale count,
        MetricScale lift
    ) {
    }

    public record SupportRange(
        int minimum,
        int maximum,
        int defaultValue
    ) {
    }

    public record SupportRules(
        SupportRange rows,
        SupportRange runs
    ) {
    }

    public record Evaluator(
        int ordinal,
        String evaluatorCode,
        String evaluatorName,
        String evaluatorDescription,
        int evaluatorVersion,
        String evaluatorFingerprint,
        String familyCode,
        String scoreGroupId,
        String uiMacroGroupCode,
        long eligibleRows,
        long problemRows,
        BigDecimal problemPrevalence
    ) {
    }

    public record Pair(
        int leftOrdinal,
        int rightOrdinal,
        long eligibleRows,
        long leftProblemRows,
        long rightProblemRows,
        long coAffectedRows,
        long unionProblemRows,
        BigDecimal coProblemRate,
        BigDecimal jaccard,
        BigDecimal lift,
        int supportRuns,
        Instant latestOccurrenceAt,
        boolean lowSupport
    ) {
    }

    public record RankedPair(
        int leftOrdinal,
        int rightOrdinal,
        int rank
    ) {
    }

    public record ClusterCapability(
        boolean available,
        String algorithm,
        String version,
        List<Object> items
    ) {

        public ClusterCapability {
            items = List.copyOf(items == null ? List.of() : items);
        }
    }

    public record FacetOption(
        String id,
        String label,
        int runCount,
        Instant latestAt,
        String configurationFingerprint
    ) {
    }

    public record Facets(
        List<FacetOption> segments,
        List<FacetOption> profiles,
        List<FacetOption> sources,
        List<FacetOption> runTypes
    ) {

        public Facets {
            segments = copy(segments);
            profiles = copy(profiles);
            sources = copy(sources);
            runTypes = copy(runTypes);
        }
    }

    public record Capabilities(
        boolean clusters,
        boolean aggregateExport
    ) {
    }

    public record AssociationResponse(
        String contractVersion,
        UUID projectId,
        Snapshot snapshot,
        Selection selection,
        Population population,
        Comparability comparability,
        ProblemPolicy problemPolicy,
        Scales scales,
        SupportRules supportRules,
        List<Evaluator> evaluators,
        List<Pair> pairs,
        List<RankedPair> rankedPairs,
        ClusterCapability clusters,
        Facets facets,
        Capabilities capabilities
    ) {

        public AssociationResponse {
            evaluators = copy(evaluators);
            pairs = copy(pairs);
            rankedPairs = copy(rankedPairs);
        }
    }

    public record OccurrenceFacts(
        long totalItems,
        List<PairOccurrence> items,
        List<RunRollup> runs,
        Map<String, Long> leftExcludedStatusCounts,
        Map<String, Long> rightExcludedStatusCounts
    ) {

        public OccurrenceFacts {
            nonNegative(totalItems, "totalItems");
            items = copy(items);
            runs = copy(runs);
            leftExcludedStatusCounts = Map.copyOf(
                leftExcludedStatusCounts == null
                    ? Map.of()
                    : leftExcludedStatusCounts
            );
            rightExcludedStatusCounts = Map.copyOf(
                rightExcludedStatusCounts == null
                    ? Map.of()
                    : rightExcludedStatusCounts
            );
        }
    }

    public record RunRollup(
        UUID runId,
        String sourceFilename,
        Instant completedAt,
        long coAffectedRows,
        long eligibleRows,
        BigDecimal coProblemRate
    ) {
    }

    public record PairOccurrence(
        UUID runId,
        String sourceFilename,
        Instant completedAt,
        UUID rowId,
        int rowNumber,
        String contentVisibility,
        String systemVerdict,
        String effectiveVerdict,
        OccurrenceResult leftResult,
        OccurrenceResult rightResult
    ) {
    }

    public record OccurrenceResult(
        String resultPresence,
        String status,
        BigDecimal score,
        String scoreScaleVersion,
        BigDecimal problemThreshold,
        List<String> problemBasis,
        String reason,
        boolean hasEvidence,
        UUID rowEvaluationId
    ) {

        public OccurrenceResult {
            problemBasis = List.copyOf(
                problemBasis == null ? List.of() : problemBasis
            );
        }
    }

    public record OccurrencesResponse(
        String contractVersion,
        UUID projectId,
        String snapshotToken,
        Pair pair,
        Evaluator leftEvaluator,
        Evaluator rightEvaluator,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<RunRollup> runs,
        Map<String, Long> leftExcludedStatusCounts,
        Map<String, Long> rightExcludedStatusCounts,
        List<PairOccurrence> items
    ) {

        public OccurrencesResponse {
            runs = copy(runs);
            items = copy(items);
            leftExcludedStatusCounts = Map.copyOf(
                leftExcludedStatusCounts == null
                    ? Map.of()
                    : leftExcludedStatusCounts
            );
            rightExcludedStatusCounts = Map.copyOf(
                rightExcludedStatusCounts == null
                    ? Map.of()
                    : rightExcludedStatusCounts
            );
        }
    }

    public static BigDecimal jaccard(long intersection, long union) {
        return ratio(intersection, union);
    }

    public static BigDecimal coProblemRate(long intersection, long eligible) {
        return ratio(intersection, eligible);
    }

    public static BigDecimal lift(
        long intersection,
        long leftProblems,
        long rightProblems,
        long eligible
    ) {
        if (eligible <= 0 || leftProblems <= 0 || rightProblems <= 0) {
            return null;
        }
        return BigDecimal.valueOf(intersection)
            .multiply(BigDecimal.valueOf(eligible))
            .divide(
                BigDecimal.valueOf(leftProblems)
                    .multiply(BigDecimal.valueOf(rightProblems)),
                12,
                java.math.RoundingMode.HALF_UP
            )
            .stripTrailingZeros();
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator)
            .divide(
                BigDecimal.valueOf(denominator),
                12,
                java.math.RoundingMode.HALF_UP
            )
            .stripTrailingZeros();
    }

    private static <T> List<T> copy(List<T> values) {
        return List.copyOf(values == null ? List.of() : values);
    }

    private static Set<String> normalizedSet(
        Set<String> values,
        Set<String> allowed,
        String field
    ) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = values.stream()
            .map(value -> value == null ? "" : value.trim().toUpperCase())
            .filter(value -> !value.isEmpty())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!allowed.containsAll(normalized)) {
            throw new IllegalArgumentException(field + " contains unsupported values");
        }
        return normalized;
    }

    private static String required(String value, String field) {
        String normalized = optional(value, 500, field);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return normalized;
    }

    private static String optional(String value, int max, String field) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > max) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return normalized;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static void nonNegative(long value, String field) {
        if (value < 0) {
            throw new IllegalArgumentException(field + " cannot be negative");
        }
    }
}
