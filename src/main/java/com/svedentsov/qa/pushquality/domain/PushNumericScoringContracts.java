package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned, non-executable profile formula and immutable calculation facts.
 */
public final class PushNumericScoringContracts {

    public static final String FORMULA_SCHEMA_VERSION =
        "push-profile-score-formula-v2";
    public static final String FORMULA_SNAPSHOT_VERSION =
        "push-profile-score-formula-snapshot-v1";
    public static final String FORMULA_ENGINE_VERSION =
        "push-weighted-group-score-v1";
    public static final String ROW_SCORE_SNAPSHOT_VERSION =
        "push-row-score-formula-result-v1";
    public static final String AUDIT_SCORE_SNAPSHOT_VERSION =
        "push-audit-score-formula-result-v1";
    public static final String FORMULA_PREVIEW_VERSION =
        "push-score-formula-preview-v1";

    private PushNumericScoringContracts() {
    }

    public enum Reducer {
        WEIGHTED_MEAN
    }

    public enum MissingResultPolicy {
        EXCLUDE_WITH_COVERAGE,
        NO_SCORE_IF_INCOMPLETE
    }

    public enum ScoreState {
        COMPLETE,
        INCOMPLETE,
        UNAVAILABLE
    }

    public enum DisplayRoundingMode {
        HALF_UP
    }

    public record ScoreGroup(
        String groupId,
        String label,
        int weight,
        int order
    ) {

        public ScoreGroup {
            groupId = machineCode(groupId, "groupId", 80);
            label = bounded(label, "label", 160);
            percentageWeight(weight, "group weight");
            if (order < 0 || order > 99) {
                throw new IllegalArgumentException(
                    "group order must be within [0, 99]"
                );
            }
        }
    }

    public record EvaluatorWeight(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        int weight
    ) {

        public EvaluatorWeight {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = machineCode(groupId, "groupId", 80);
            percentageWeight(weight, "evaluator weight");
        }
    }

    /**
     * Contiguous [lowerInclusive, upperExclusive) display interval. The last
     * interval also includes exactly 1.0.
     */
    public record DisplayBand(
        String bandCode,
        String label,
        BigDecimal lowerInclusive,
        BigDecimal upperExclusive,
        String colorToken
    ) {

        public DisplayBand {
            bandCode = machineCode(bandCode, "bandCode", 80);
            label = bounded(label, "label", 160);
            lowerInclusive = fraction(lowerInclusive, "lowerInclusive");
            upperExclusive = fraction(upperExclusive, "upperExclusive");
            if (lowerInclusive.compareTo(upperExclusive) >= 0) {
                throw new IllegalArgumentException(
                    "display band must have a positive interval"
                );
            }
            colorToken = bounded(colorToken, "colorToken", 80);
            if (!colorToken.matches("[a-z][a-z0-9-]*")) {
                throw new IllegalArgumentException(
                    "colorToken must be a safe design token"
                );
            }
        }
    }

    public record RoundingPolicy(
        DisplayRoundingMode mode,
        int displayScale
    ) {

        public RoundingPolicy {
            Objects.requireNonNull(mode, "mode");
            if (displayScale < 0 || displayScale > 3) {
                throw new IllegalArgumentException(
                    "displayScale must be within [0, 3]"
                );
            }
        }

        public RoundingMode javaMode() {
            return switch (mode) {
                case HALF_UP -> RoundingMode.HALF_UP;
            };
        }
    }

    /**
     * Typed profile-owned formula. It contains no SQL, JavaScript or free-form
     * executable expression.
     */
    public record ScoreFormulaDefinition(
        String schemaVersion,
        Reducer reducer,
        List<ScoreGroup> groups,
        List<EvaluatorWeight> evaluatorWeights,
        MissingResultPolicy missingResultPolicy,
        BigDecimal minimumCoverage,
        List<DisplayBand> displayBands,
        RoundingPolicy roundingPolicy
    ) {

        public ScoreFormulaDefinition {
            if (!FORMULA_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score formula schema"
                );
            }
            reducer = Objects.requireNonNull(reducer, "reducer");
            groups = immutableBounded(groups, "groups", 1, 20);
            evaluatorWeights = immutableBounded(
                evaluatorWeights,
                "evaluatorWeights",
                1,
                120
            );
            missingResultPolicy = Objects.requireNonNull(
                missingResultPolicy,
                "missingResultPolicy"
            );
            minimumCoverage = fraction(
                minimumCoverage,
                "minimumCoverage"
            );
            if (minimumCoverage.signum() == 0) {
                throw new IllegalArgumentException(
                    "minimumCoverage must be positive"
                );
            }
            displayBands = immutableBounded(
                displayBands,
                "displayBands",
                1,
                10
            );
            roundingPolicy = Objects.requireNonNull(
                roundingPolicy,
                "roundingPolicy"
            );
            validateGroups(groups, evaluatorWeights);
            validateBands(displayBands);
        }

        private static void validateGroups(
            List<ScoreGroup> groups,
            List<EvaluatorWeight> bindings
        ) {
            Set<String> groupIds = new HashSet<>();
            Set<Integer> orders = new HashSet<>();
            int groupWeight = 0;
            for (ScoreGroup group : groups) {
                if (!groupIds.add(group.groupId())
                    || !orders.add(group.order())) {
                    throw new IllegalArgumentException(
                        "score groups must have unique ids and order"
                    );
                }
                groupWeight += group.weight();
            }
            if (groupWeight != 100) {
                throw new IllegalArgumentException(
                    "score group weights must sum to 100"
                );
            }
            Set<String> evaluators = new HashSet<>();
            for (EvaluatorWeight binding : bindings) {
                if (!groupIds.contains(binding.groupId())
                    || !evaluators.add(binding.evaluatorCode())) {
                    throw new IllegalArgumentException(
                        "each evaluator must belong to one existing score group"
                    );
                }
            }
            for (String groupId : groupIds) {
                int evaluatorWeight = bindings.stream()
                    .filter(binding -> groupId.equals(binding.groupId()))
                    .mapToInt(EvaluatorWeight::weight)
                    .sum();
                if (evaluatorWeight != 100) {
                    throw new IllegalArgumentException(
                        "evaluator weights in every group must sum to 100"
                    );
                }
            }
        }

        private static void validateBands(List<DisplayBand> bands) {
            Set<String> codes = new HashSet<>();
            BigDecimal expectedLower = BigDecimal.ZERO;
            for (DisplayBand band : bands) {
                if (!codes.add(band.bandCode())
                    || band.lowerInclusive().compareTo(expectedLower) != 0) {
                    throw new IllegalArgumentException(
                        "display bands must be unique and contiguous"
                    );
                }
                expectedLower = band.upperExclusive();
            }
            if (expectedLower.compareTo(BigDecimal.ONE) != 0) {
                throw new IllegalArgumentException(
                    "display bands must cover the full [0, 1] range"
                );
            }
        }
    }

    public record ScoreFormulaSnapshot(
        String snapshotVersion,
        String engineVersion,
        ScoreFormulaDefinition definition,
        String formulaDigest
    ) {

        public ScoreFormulaSnapshot {
            if (!FORMULA_SNAPSHOT_VERSION.equals(snapshotVersion)
                || !FORMULA_ENGINE_VERSION.equals(engineVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score formula snapshot"
                );
            }
            Objects.requireNonNull(definition, "definition");
            formulaDigest = hash(formulaDigest, "formulaDigest");
        }
    }

    public record FormulaPreviewGroup(
        String groupId,
        String label,
        int configuredWeight,
        BigDecimal score,
        BigDecimal displayScore,
        BigDecimal weightedContribution
    ) {

        public FormulaPreviewGroup {
            groupId = machineCode(groupId, "groupId", 80);
            label = bounded(label, "label", 160);
            percentageWeight(configuredWeight, "group weight");
            score = fraction(score, "score");
            displayScore = optionalPercentage(
                displayScore,
                "displayScore"
            );
            weightedContribution = fraction(
                weightedContribution,
                "weightedContribution"
            );
        }
    }

    public record FormulaPreviewEvaluator(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        BigDecimal rawScore,
        BigDecimal effectiveWeight,
        BigDecimal weightedContribution
    ) {

        public FormulaPreviewEvaluator {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = machineCode(groupId, "groupId", 80);
            rawScore = fraction(rawScore, "rawScore");
            effectiveWeight = fraction(
                effectiveWeight,
                "effectiveWeight"
            );
            weightedContribution = fraction(
                weightedContribution,
                "weightedContribution"
            );
        }
    }

    /**
     * Safe, non-persisted preview calculated by the production formula
     * engine. It contains no executable expression and no model output.
     */
    public record ScoreFormulaPreview(
        String contractVersion,
        String engineVersion,
        String formulaDigest,
        BigDecimal score,
        BigDecimal displayScore,
        String bandCode,
        List<FormulaPreviewGroup> groups,
        List<FormulaPreviewEvaluator> evaluators
    ) {

        public ScoreFormulaPreview {
            if (!FORMULA_PREVIEW_VERSION.equals(contractVersion)
                || !FORMULA_ENGINE_VERSION.equals(engineVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score formula preview"
                );
            }
            formulaDigest = hash(formulaDigest, "formulaDigest");
            score = fraction(score, "score");
            displayScore = optionalPercentage(
                displayScore,
                "displayScore"
            );
            bandCode = machineCode(bandCode, "bandCode", 80);
            groups = immutableBounded(groups, "groups", 1, 20);
            evaluators = immutableBounded(
                evaluators,
                "evaluators",
                1,
                120
            );
        }
    }

    public record EvaluatorContribution(
        String evaluatorCode,
        UUID evaluatorVersionId,
        String groupId,
        EvaluatorApplicability applicability,
        EvaluatorExecutionStatus executionStatus,
        BigDecimal configuredWeight,
        BigDecimal effectiveWeight,
        BigDecimal rawScore,
        BigDecimal weightedContribution
    ) {

        public EvaluatorContribution {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = machineCode(groupId, "groupId", 80);
            Objects.requireNonNull(applicability, "applicability");
            Objects.requireNonNull(executionStatus, "executionStatus");
            configuredWeight = fraction(
                configuredWeight,
                "configuredWeight"
            );
            effectiveWeight = optionalFraction(
                effectiveWeight,
                "effectiveWeight"
            );
            rawScore = optionalFraction(rawScore, "rawScore");
            weightedContribution = optionalFraction(
                weightedContribution,
                "weightedContribution"
            );
            boolean scored = applicability
                == EvaluatorApplicability.APPLICABLE
                && executionStatus == EvaluatorExecutionStatus.COMPLETED;
            if (scored != (rawScore != null)
                || (effectiveWeight == null)
                != (weightedContribution == null)
                || effectiveWeight != null && rawScore == null) {
                throw new IllegalArgumentException(
                    "evaluator contribution does not match execution state"
                );
            }
        }
    }

    public record GroupScore(
        String groupId,
        int configuredWeight,
        BigDecimal score,
        BigDecimal coverage,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight
    ) {

        public GroupScore {
            groupId = machineCode(groupId, "groupId", 80);
            percentageWeight(configuredWeight, "group weight");
            score = optionalFraction(score, "score");
            coverage = optionalFraction(coverage, "coverage");
            applicableWeight = fraction(
                applicableWeight,
                "applicableWeight"
            );
            completedWeight = fraction(
                completedWeight,
                "completedWeight"
            );
            failedWeight = fraction(failedWeight, "failedWeight");
            notApplicableWeight = fraction(
                notApplicableWeight,
                "notApplicableWeight"
            );
        }
    }

    /**
     * Immutable calculation snapshot persisted with one row evaluation.
     */
    public record RowScoreSnapshot(
        String snapshotVersion,
        String engineVersion,
        String formulaDigest,
        ScoreState state,
        BigDecimal score,
        BigDecimal coverage,
        BigDecimal expectedWeight,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        BigDecimal effectiveScoreWeight,
        BigDecimal displayScore,
        String bandCode,
        List<GroupScore> groups,
        List<EvaluatorContribution> evaluatorContributions
    ) {

        public RowScoreSnapshot {
            if (!ROW_SCORE_SNAPSHOT_VERSION.equals(snapshotVersion)
                || !FORMULA_ENGINE_VERSION.equals(engineVersion)) {
                throw new IllegalArgumentException(
                    "unsupported row score snapshot"
                );
            }
            formulaDigest = hash(formulaDigest, "formulaDigest");
            state = Objects.requireNonNull(state, "state");
            score = optionalFraction(score, "score");
            coverage = optionalFraction(coverage, "coverage");
            expectedWeight = fraction(expectedWeight, "expectedWeight");
            applicableWeight = fraction(
                applicableWeight,
                "applicableWeight"
            );
            completedWeight = fraction(
                completedWeight,
                "completedWeight"
            );
            failedWeight = fraction(failedWeight, "failedWeight");
            notApplicableWeight = fraction(
                notApplicableWeight,
                "notApplicableWeight"
            );
            effectiveScoreWeight = fraction(
                effectiveScoreWeight,
                "effectiveScoreWeight"
            );
            displayScore = optionalPercentage(displayScore, "displayScore");
            bandCode = bandCode == null
                ? null
                : machineCode(bandCode, "bandCode", 80);
            groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
            evaluatorContributions = List.copyOf(Objects.requireNonNull(
                evaluatorContributions,
                "evaluatorContributions"
            ));
            if (state == ScoreState.UNAVAILABLE && score != null
                || score == null && displayScore != null
                || state != ScoreState.COMPLETE && bandCode != null) {
                throw new IllegalArgumentException(
                    "row score state does not match its calculation"
                );
            }
        }
    }

    /**
     * One planned row cell for audit-level aggregation. A missing snapshot is
     * an observable technical gap, not an instruction to drop the row from
     * the denominator.
     */
    public record AuditRowScore(
        UUID rowId,
        RowScoreSnapshot scoreSnapshot
    ) {

        public AuditRowScore {
            Objects.requireNonNull(rowId, "rowId");
        }
    }

    public record AuditGroupScore(
        String groupId,
        int configuredWeight,
        BigDecimal score,
        BigDecimal coverage,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        int scoredRowCount
    ) {

        public AuditGroupScore {
            groupId = machineCode(groupId, "groupId", 80);
            percentageWeight(configuredWeight, "group weight");
            score = optionalFraction(score, "score");
            coverage = optionalFraction(coverage, "coverage");
            applicableWeight = fraction(
                applicableWeight,
                "applicableWeight"
            );
            completedWeight = fraction(
                completedWeight,
                "completedWeight"
            );
            failedWeight = fraction(failedWeight, "failedWeight");
            notApplicableWeight = fraction(
                notApplicableWeight,
                "notApplicableWeight"
            );
            if (scoredRowCount < 0) {
                throw new IllegalArgumentException(
                    "scoredRowCount must not be negative"
                );
            }
        }
    }

    /**
     * Immutable audit calculation. Weight totals are normalized to one
     * planned row so they remain comparable to row snapshots; row counters
     * preserve the exact population used by the calculation.
     */
    public record AuditScoreSnapshot(
        String snapshotVersion,
        String engineVersion,
        String formulaDigest,
        ScoreState state,
        BigDecimal score,
        BigDecimal coverage,
        BigDecimal expectedWeight,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        BigDecimal displayScore,
        String bandCode,
        int totalRowCount,
        int scoredRowCount,
        int incompleteRowCount,
        int unavailableRowCount,
        List<AuditGroupScore> groups
    ) {

        public AuditScoreSnapshot {
            if (!AUDIT_SCORE_SNAPSHOT_VERSION.equals(snapshotVersion)
                || !FORMULA_ENGINE_VERSION.equals(engineVersion)) {
                throw new IllegalArgumentException(
                    "unsupported audit score snapshot"
                );
            }
            formulaDigest = hash(formulaDigest, "formulaDigest");
            state = Objects.requireNonNull(state, "state");
            score = optionalFraction(score, "score");
            coverage = optionalFraction(coverage, "coverage");
            expectedWeight = fraction(expectedWeight, "expectedWeight");
            applicableWeight = fraction(
                applicableWeight,
                "applicableWeight"
            );
            completedWeight = fraction(
                completedWeight,
                "completedWeight"
            );
            failedWeight = fraction(failedWeight, "failedWeight");
            notApplicableWeight = fraction(
                notApplicableWeight,
                "notApplicableWeight"
            );
            displayScore = optionalPercentage(displayScore, "displayScore");
            bandCode = bandCode == null
                ? null
                : machineCode(bandCode, "bandCode", 80);
            if (totalRowCount < 1
                || scoredRowCount < 0
                || scoredRowCount > totalRowCount
                || incompleteRowCount < 0
                || incompleteRowCount > totalRowCount
                || unavailableRowCount < 0
                || unavailableRowCount > incompleteRowCount
                || state == ScoreState.UNAVAILABLE && score != null
                || score == null && displayScore != null
                || state != ScoreState.COMPLETE && bandCode != null) {
                throw new IllegalArgumentException(
                    "audit score state or counters are invalid"
                );
            }
            groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
        }
    }

    private static void percentageWeight(int value, String field) {
        if (value < 1 || value > 100) {
            throw new IllegalArgumentException(
                field + " must be within [1, 100]"
            );
        }
    }

    private static BigDecimal optionalPercentage(
        BigDecimal value,
        String field
    ) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(
                field + " must be within [0, 100]"
            );
        }
        return value.stripTrailingZeros();
    }

    private static BigDecimal optionalFraction(
        BigDecimal value,
        String field
    ) {
        return value == null ? null : fraction(value, field);
    }

    private static BigDecimal fraction(BigDecimal value, String field) {
        Objects.requireNonNull(value, field);
        if (value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.ONE) > 0
            || value.stripTrailingZeros().scale() > 12) {
            throw new IllegalArgumentException(
                field + " must be a decimal within [0, 1]"
            );
        }
        return value.stripTrailingZeros();
    }

    private static String machineCode(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = bounded(value, field, maxLength).toUpperCase();
        if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String hash(String value, String field) {
        String normalized = bounded(value, field, 64).toLowerCase();
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return normalized;
    }

    private static String bounded(
        String value,
        String field,
        int maxLength
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static <T> List<T> immutableBounded(
        List<T> values,
        String field,
        int minimum,
        int maximum
    ) {
        List<T> copy = List.copyOf(Objects.requireNonNull(values, field));
        if (copy.size() < minimum || copy.size() > maximum
            || copy.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " has invalid size");
        }
        return copy;
    }
}
