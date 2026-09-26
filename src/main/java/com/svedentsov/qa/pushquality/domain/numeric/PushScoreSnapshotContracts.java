package com.svedentsov.qa.pushquality.domain.numeric;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;

/** Immutable score formula, policy, preview, row, and audit snapshots. */
public final class PushScoreSnapshotContracts {
    private PushScoreSnapshotContracts() {
    }

    public static final String FORMULA_SNAPSHOT_VERSION =
        "push-profile-score-formula-snapshot-v1";

    public static final String ROW_SCORE_SNAPSHOT_VERSION =
        "push-row-score-formula-result-v1";

    public static final String AUDIT_SCORE_SNAPSHOT_VERSION =
        "push-audit-score-formula-result-v1";

    public static final String FORMULA_PREVIEW_VERSION =
        "push-score-formula-preview-v1";

    public static final String DECISION_POLICY_PREVIEW_VERSION =
        "push-score-decision-policy-preview-v1";

    public static final String DECISION_POLICY_SNAPSHOT_VERSION =
        "push-score-decision-policy-snapshot-v1";

    public enum ScoreState {
        COMPLETE,
        INCOMPLETE,
        UNAVAILABLE
    }

    public record ScoreDecisionPolicySnapshot(
        String snapshotVersion,
        ScoreDecisionPolicy definition,
        String policyDigest
    ) {

        public ScoreDecisionPolicySnapshot {
            if (!DECISION_POLICY_SNAPSHOT_VERSION.equals(snapshotVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score decision policy snapshot"
                );
            }
            definition = Objects.requireNonNull(definition, "definition");
            policyDigest = hash(policyDigest, "policyDigest");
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
        BigDecimal weightedContribution,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal coverage,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal applicableWeight,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal completedWeight,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal failedWeight,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal notApplicableWeight
    ) {

        public FormulaPreviewGroup(
            String groupId,
            String label,
            int configuredWeight,
            BigDecimal score,
            BigDecimal displayScore,
            BigDecimal weightedContribution
        ) {
            this(
                groupId,
                label,
                configuredWeight,
                score,
                displayScore,
                weightedContribution,
                null,
                null,
                null,
                null,
                null
            );
        }

        public FormulaPreviewGroup {
            groupId = machineCode(groupId, "groupId", 80);
            label = bounded(label, "label", 160);
            percentageWeight(configuredWeight, "group weight");
            score = optionalFraction(score, "score");
            displayScore = optionalPercentage(
                displayScore,
                "displayScore"
            );
            weightedContribution = optionalFraction(
                weightedContribution,
                "weightedContribution"
            );
            coverage = optionalFraction(coverage, "coverage");
            applicableWeight = optionalFraction(
                applicableWeight,
                "applicableWeight"
            );
            completedWeight = optionalFraction(
                completedWeight,
                "completedWeight"
            );
            failedWeight = optionalFraction(failedWeight, "failedWeight");
            notApplicableWeight = optionalFraction(
                notApplicableWeight,
                "notApplicableWeight"
            );
            if ((score == null) != (displayScore == null)
                || (score == null) != (weightedContribution == null)) {
                throw new IllegalArgumentException(
                    "preview group score and coverage lineage is incomplete"
                );
            }
        }
    }

    public record FormulaPreviewEvaluator(
        String evaluatorCode,
        UUID evaluatorVersionId,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String groupId,
        BigDecimal rawScore,
        BigDecimal effectiveWeight,
        BigDecimal weightedContribution,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String applicability,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String executionStatus,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String reasonCode
    ) {

        public FormulaPreviewEvaluator(
            String evaluatorCode,
            UUID evaluatorVersionId,
            String groupId,
            BigDecimal rawScore,
            BigDecimal effectiveWeight,
            BigDecimal weightedContribution
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                groupId,
                rawScore,
                effectiveWeight,
                weightedContribution,
                null,
                null,
                null
            );
        }

        public FormulaPreviewEvaluator {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = nullableMachineCode(groupId, "groupId", 80);
            rawScore = optionalFraction(rawScore, "rawScore");
            effectiveWeight = optionalFraction(
                effectiveWeight,
                "effectiveWeight"
            );
            weightedContribution = optionalFraction(
                weightedContribution,
                "weightedContribution"
            );
            applicability = nullableMachineCode(
                applicability,
                "applicability",
                80
            );
            executionStatus = nullableMachineCode(
                executionStatus,
                "executionStatus",
                80
            );
            reasonCode = nullableMachineCode(
                reasonCode,
                "reasonCode",
                120
            );
            if ((effectiveWeight == null) != (weightedContribution == null)
                || effectiveWeight != null && rawScore == null
                || (applicability == null) != (executionStatus == null)) {
                throw new IllegalArgumentException(
                    "preview evaluator contribution lineage is incomplete"
                );
            }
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
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, String> localBandCodes,
        List<FormulaPreviewGroup> groups,
        List<FormulaPreviewEvaluator> evaluators,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ScoreState scoreState,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal coverage,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushEvaluationAggregationContracts.Verdict finalVerdict,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushDecisionPolicyRuntimeContracts.RowDecisionProvenance
            decisionPolicyOutcome,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<String> reasonCodes,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String decisionPolicyVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String decisionPolicyDigest
    ) {

        public ScoreFormulaPreview(
            String contractVersion,
            String engineVersion,
            String formulaDigest,
            BigDecimal score,
            BigDecimal displayScore,
            String bandCode,
            Map<String, String> localBandCodes,
            List<FormulaPreviewGroup> groups,
            List<FormulaPreviewEvaluator> evaluators
        ) {
            this(
                contractVersion,
                engineVersion,
                formulaDigest,
                score,
                displayScore,
                bandCode,
                localBandCodes,
                groups,
                evaluators,
                null,
                null,
                null,
                null,
                null,
                null,
                null
            );
        }

        public ScoreFormulaPreview(
            String contractVersion,
            String engineVersion,
            String formulaDigest,
            BigDecimal score,
            BigDecimal displayScore,
            String bandCode,
            List<FormulaPreviewGroup> groups,
            List<FormulaPreviewEvaluator> evaluators
        ) {
            this(
                contractVersion,
                engineVersion,
                formulaDigest,
                score,
                displayScore,
                bandCode,
                Map.of(),
                groups,
                evaluators,
                null,
                null,
                null,
                null,
                null,
                null,
                null
            );
        }

        public ScoreFormulaPreview {
            boolean policyPreview = DECISION_POLICY_PREVIEW_VERSION.equals(
                contractVersion
            );
            localBandCodes = localBandCodes == null
                ? Map.of()
                : Map.copyOf(localBandCodes);
            if ((!FORMULA_PREVIEW_VERSION.equals(contractVersion)
                && !policyPreview)
                || !FORMULA_ENGINE_VERSION.equals(engineVersion)) {
                throw new IllegalArgumentException(
                    "unsupported score formula preview"
                );
            }
            formulaDigest = hash(formulaDigest, "formulaDigest");
            score = optionalFraction(score, "score");
            displayScore = optionalPercentage(
                displayScore,
                "displayScore"
            );
            bandCode = nullableMachineCode(bandCode, "bandCode", 80);
            groups = immutableBounded(groups, "groups", 0, 20);
            evaluators = immutableBounded(
                evaluators,
                "evaluators",
                1,
                120
            );
            coverage = optionalFraction(coverage, "coverage");
            reasonCodes = reasonCodes == null
                ? null
                : immutableBounded(reasonCodes, "reasonCodes", 0, 240)
                    .stream()
                    .map(value -> machineCode(value, "reasonCode", 160))
                    .toList();
            decisionPolicyVersion = decisionPolicyVersion == null
                ? null
                : bounded(
                    decisionPolicyVersion,
                    "decisionPolicyVersion",
                    80
                );
            decisionPolicyDigest = decisionPolicyDigest == null
                ? null
                : hash(decisionPolicyDigest, "decisionPolicyDigest");
            if (!policyPreview && ((score == null) != (displayScore == null)
                || (score == null) != (bandCode == null)
                || scoreState != null
                || coverage != null || finalVerdict != null
                || decisionPolicyOutcome != null || reasonCodes != null
                || decisionPolicyVersion != null
                || decisionPolicyDigest != null)) {
                throw new IllegalArgumentException(
                    "legacy formula preview cannot carry policy lineage"
                );
            }
            if (policyPreview && (scoreState == null
                || finalVerdict == null
                || decisionPolicyOutcome == null
                || reasonCodes == null
                || decisionPolicyVersion == null
                || decisionPolicyDigest == null
                || (score == null) != (displayScore == null))) {
                throw new IllegalArgumentException(
                    "decision policy preview lineage is incomplete"
                );
            }
            if (policyPreview && (
                !DECISION_POLICY_SCHEMA_VERSION.equals(
                    decisionPolicyVersion
                )
                || !DECISION_POLICY_SNAPSHOT_VERSION.equals(
                    decisionPolicyOutcome.policySnapshotVersion()
                )
                || !decisionPolicyDigest.equals(
                    decisionPolicyOutcome.policyDigest()
                )
                || finalVerdict != decisionPolicyOutcome.finalVerdict()
            )) {
                throw new IllegalArgumentException(
                    "decision policy preview lineage does not match"
                );
            }
        }
    }

    public record EvaluatorContribution(
        String evaluatorCode,
        UUID evaluatorVersionId,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        String groupId,
        EvaluatorApplicability applicability,
        EvaluatorExecutionStatus executionStatus,
        BigDecimal configuredWeight,
        BigDecimal effectiveWeight,
        BigDecimal rawScore,
        BigDecimal weightedContribution,
        @JsonInclude(JsonInclude.Include.ALWAYS)
        Boolean participatesInCalculation
    ) {

        public EvaluatorContribution {
            evaluatorCode = machineCode(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            groupId = nullableMachineCode(groupId, "groupId", 80);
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
            participatesInCalculation = participatesInCalculation == null
                || participatesInCalculation;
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
        List<EvaluatorContribution> evaluatorContributions,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, String> localBandCodes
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
            localBandCodes = localBandCodes == null
                ? Map.of()
                : Map.copyOf(localBandCodes);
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
        List<AuditGroupScore> groups,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, String> localBandCodes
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
            localBandCodes = localBandCodes == null
                ? Map.of()
                : Map.copyOf(localBandCodes);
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

    private static String nullableMachineCode(
        String value,
        String field,
        int maxLength
    ) {
        return value == null ? null : machineCode(value, field, maxLength);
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
