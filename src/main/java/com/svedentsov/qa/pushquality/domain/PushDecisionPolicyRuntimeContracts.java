package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .BatchDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreQualityZone;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneScope;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.DECISION_POLICY_SNAPSHOT_VERSION;

/**
 * Typed runtime provenance produced while applying one frozen profile-owned
 * decision policy. The row projection persists this trace as a typed value
 * inside display metrics, so explanation/export readers can expose the same
 * fired-rule lineage without re-running policy logic.
 */
public final class PushDecisionPolicyRuntimeContracts {

    private PushDecisionPolicyRuntimeContracts() {
    }

    public enum FloorEvaluationState {
        SATISFIED,
        BREACHED,
        NOT_APPLICABLE,
        UNAVAILABLE;

        public boolean appliesReviewAction() {
            return this == BREACHED || this == UNAVAILABLE;
        }
    }

    public record FloorEvaluation(
        ScoreFloorScope scope,
        String target,
        UUID evaluatorVersionId,
        BigDecimal minimumScore,
        ScoreThresholdOperator operator,
        BigDecimal observedScore,
        ReviewAction action,
        FloorEvaluationState state,
        boolean advisory,
        boolean hardGate
    ) {

        public FloorEvaluation {
            Objects.requireNonNull(scope, "scope");
            target = machineCode(target, "target", 120);
            minimumScore = fraction(minimumScore, "minimumScore");
            if (minimumScore.compareTo(BigDecimal.ONE) == 0) {
                throw new IllegalArgumentException(
                    "continuous score floor cannot require exact 1.0"
                );
            }
            operator = operator == null
                ? ScoreThresholdOperator.GREATER_THAN_OR_EQUAL
                : operator;
            observedScore = optionalFraction(
                observedScore,
                "observedScore"
            );
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(state, "state");
            if (scope == ScoreFloorScope.GROUP
                && (evaluatorVersionId != null || advisory)) {
                throw new IllegalArgumentException(
                    "group floor cannot carry evaluator lineage or advisory"
                );
            }
            if (state == FloorEvaluationState.SATISFIED
                || state == FloorEvaluationState.BREACHED) {
                Objects.requireNonNull(observedScore, "observedScore");
            } else if (observedScore != null) {
                throw new IllegalArgumentException(
                    "non-scored floor evaluation cannot expose a score"
                );
            }
            if (state == FloorEvaluationState.SATISFIED
                || state == FloorEvaluationState.BREACHED) {
                boolean matches = operator.matches(observedScore, minimumScore);
                if (state == FloorEvaluationState.SATISFIED && !matches
                    || state == FloorEvaluationState.BREACHED && matches) {
                    throw new IllegalArgumentException(
                        "floor evaluation state must match its threshold operator"
                    );
                }
            }
        }
    }

    /** One common zone action that actually applied to a scored target. */
    public record ZoneEvaluation(
        ScoreZoneScope scope,
        String target,
        ScoreQualityZone zone,
        BigDecimal observedScore,
        ScoreZoneAction action
    ) {

        public ZoneEvaluation {
            scope = Objects.requireNonNull(scope, "scope");
            target = machineCode(target, "target", 120);
            if (scope == ScoreZoneScope.ROW && !"ROW".equals(target)) {
                throw new IllegalArgumentException(
                    "row zone evaluation target must be ROW"
                );
            }
            zone = Objects.requireNonNull(zone, "zone");
            observedScore = fraction(observedScore, "observedScore");
            action = Objects.requireNonNull(action, "action");
        }
    }

    public enum DecisionPolicySource {
        SCORE_BAND,
        SCORE_ZONE_RULE,
        GROUP_ZONE_RULE,
        EVALUATOR_ZONE_RULE,
        INCOMPLETE_RESULT,
        EVALUATOR_FLOOR,
        GROUP_FLOOR,
        FLOOR_OBSERVATION_UNAVAILABLE,
        SEMANTIC_INCOMPLETE,
        SEMANTIC_REVIEW_REQUIRED,
        FINDING_REQUIRES_HUMAN_REVIEW,
        FINDING_SEVERITY_HIGH,
        FINDING_SEVERITY_MEDIUM,
        FINDING_SEVERITY_LOW,
        PROFILE_HARD_GATE,
        DETERMINISTIC_CRITICAL_HARD_GATE
    }

    public record RowDecisionProvenance(
        String policySnapshotVersion,
        String policyDigest,
        BigDecimal observedScore,
        Verdict scoreBandVerdict,
        Verdict policyVerdict,
        boolean incompleteActionApplied,
        List<FloorEvaluation> floorEvaluations,
        List<FloorEvaluation> firedFloors,
        @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY
        )
        List<ZoneEvaluation> zoneEvaluations,
        List<DecisionPolicySource> decisionSources,
        Verdict finalVerdict,
        boolean semanticIncomplete,
        boolean semanticReviewRequired,
        boolean findingRequiresHumanReview,
        Severity maximumFindingSeverity,
        int deterministicCriticalHardGateCount
    ) {

        public static RowDecisionProvenance fromPolicyEvaluation(
            String policySnapshotVersion,
            String policyDigest,
            BigDecimal observedScore,
            Verdict scoreBandVerdict,
            Verdict policyVerdict,
            boolean incompleteActionApplied,
            List<FloorEvaluation> floorEvaluations,
            List<ZoneEvaluation> zoneEvaluations
        ) {
            List<ZoneEvaluation> zones = zoneEvaluations == null
                ? List.of()
                : List.copyOf(zoneEvaluations);
            return new RowDecisionProvenance(
                policySnapshotVersion,
                policyDigest,
                observedScore,
                scoreBandVerdict,
                policyVerdict,
                incompleteActionApplied,
                floorEvaluations,
                fired(floorEvaluations),
                zones,
                sources(
                    scoreBandVerdict,
                    incompleteActionApplied,
                    floorEvaluations,
                    zones
                ),
                policyVerdict,
                false,
                false,
                false,
                null,
                0
            );
        }

        public RowDecisionProvenance {
            policySnapshotVersion = required(
                policySnapshotVersion,
                "policySnapshotVersion"
            );
            if (!DECISION_POLICY_SNAPSHOT_VERSION.equals(
                policySnapshotVersion
            )) {
                throw new IllegalArgumentException(
                    "unsupported decision policy snapshot"
                );
            }
            policyDigest = hash(policyDigest, "policyDigest");
            observedScore = optionalFraction(
                observedScore,
                "observedScore"
            );
            Objects.requireNonNull(policyVerdict, "policyVerdict");
            floorEvaluations = List.copyOf(Objects.requireNonNull(
                floorEvaluations,
                "floorEvaluations"
            ));
            firedFloors = List.copyOf(Objects.requireNonNull(
                firedFloors,
                "firedFloors"
            ));
            zoneEvaluations = List.copyOf(zoneEvaluations == null
                ? List.of()
                : zoneEvaluations);
            if (zoneEvaluations.size() > 141) {
                throw new IllegalArgumentException(
                    "zoneEvaluations has invalid size"
                );
            }
            Set<String> zoneTargets = new HashSet<>();
            for (ZoneEvaluation zone : zoneEvaluations) {
                String key = zone.scope().name() + ':' + zone.target();
                if (!zoneTargets.add(key)) {
                    throw new IllegalArgumentException(
                        "zone evaluations must have unique targets"
                    );
                }
            }
            finalVerdict = finalVerdict == null
                ? policyVerdict
                : finalVerdict;
            Verdict expectedFinalVerdict = expectedFinalVerdict(
                policyVerdict,
                floorEvaluations,
                zoneEvaluations,
                semanticIncomplete,
                semanticReviewRequired,
                findingRequiresHumanReview,
                maximumFindingSeverity,
                deterministicCriticalHardGateCount
            );
            if (policyVerdict == Verdict.BLOCK
                && !hasBlockingFloor(floorEvaluations)
                && !hasBlockingZone(zoneEvaluations)
                || scoreBandVerdict == Verdict.BLOCK
                || deterministicCriticalHardGateCount < 0
                || finalVerdict != expectedFinalVerdict
                || deterministicCriticalHardGateCount > 0
                    && maximumFindingSeverity != Severity.CRITICAL
                || maximumFindingSeverity == Severity.CRITICAL
                    && deterministicCriticalHardGateCount == 0) {
                throw new IllegalArgumentException(
                    "final decision signals are inconsistent"
                );
            }
            List<FloorEvaluation> expectedFiredFloors = fired(
                floorEvaluations
            );
            if (!expectedFiredFloors.equals(firedFloors)) {
                throw new IllegalArgumentException(
                    "fired floors must exactly match action-requiring floors"
                );
            }
            if ((observedScore == null) != (scoreBandVerdict == null)
                || observedScore == null && !incompleteActionApplied
                || observedScore == null && zoneEvaluations.stream().anyMatch(
                    zone -> zone.scope() == ScoreZoneScope.ROW
                )
                || scoreBandVerdict == Verdict.BLOCK
                || policyVerdict == Verdict.BLOCK
                    && !hasBlockingFloor(floorEvaluations)
                    && !hasBlockingZone(zoneEvaluations)) {
                throw new IllegalArgumentException(
                    "row score-band provenance is inconsistent"
                );
            }
            Verdict expectedPolicyVerdict = scoreBandVerdict == null
                ? Verdict.REVIEW
                : scoreBandVerdict;
            if (incompleteActionApplied
                || !expectedFiredFloors.isEmpty()) {
                expectedPolicyVerdict = Verdict.worst(
                    expectedPolicyVerdict,
                    Verdict.REVIEW
                );
            }
            if (hasBlockingFloor(floorEvaluations)) {
                expectedPolicyVerdict = Verdict.BLOCK;
            }
            for (ZoneEvaluation zone : zoneEvaluations) {
                expectedPolicyVerdict = Verdict.worst(
                    expectedPolicyVerdict,
                    zoneVerdict(zone.action())
                );
            }
            if (policyVerdict != expectedPolicyVerdict) {
                throw new IllegalArgumentException(
                    "row policy verdict is inconsistent"
                );
            }
            LinkedHashSet<DecisionPolicySource> expectedSources =
                new LinkedHashSet<>(sources(
                    scoreBandVerdict,
                    incompleteActionApplied,
                    floorEvaluations,
                    zoneEvaluations
                ));
            appendFinalSources(
                expectedSources,
                semanticIncomplete,
                semanticReviewRequired,
                findingRequiresHumanReview,
                maximumFindingSeverity,
                deterministicCriticalHardGateCount
            );
            List<DecisionPolicySource> suppliedSources = List.copyOf(
                Objects.requireNonNull(decisionSources, "decisionSources")
            );
            if (suppliedSources.size() != expectedSources.size()
                || !expectedSources.containsAll(suppliedSources)) {
                throw new IllegalArgumentException(
                    "decision sources must exactly match persisted facts"
                );
            }
            decisionSources = List.copyOf(expectedSources);
        }

        public RowDecisionProvenance withFinalDecision(
            Verdict verdict,
            boolean semanticIncompleteSignal,
            boolean semanticReviewSignal,
            boolean findingReviewSignal,
            Severity maximumSeverity,
            int hardGateCount
        ) {
            LinkedHashSet<DecisionPolicySource> sources =
                new LinkedHashSet<>(decisionSources);
            appendFinalSources(
                sources,
                semanticIncompleteSignal,
                semanticReviewSignal,
                findingReviewSignal,
                maximumSeverity,
                hardGateCount
            );
            return new RowDecisionProvenance(
                policySnapshotVersion,
                policyDigest,
                observedScore,
                scoreBandVerdict,
                policyVerdict,
                incompleteActionApplied,
                floorEvaluations,
                firedFloors,
                zoneEvaluations,
                List.copyOf(sources),
                verdict,
                semanticIncompleteSignal,
                semanticReviewSignal,
                findingReviewSignal,
                maximumSeverity,
                hardGateCount
            );
        }

        public RowDecisionProvenance withFinalDecision(
            Verdict verdict,
            boolean semanticIncompleteSignal,
            boolean findingReviewSignal,
            Severity maximumSeverity,
            int hardGateCount
        ) {
            return withFinalDecision(
                verdict,
                semanticIncompleteSignal,
                false,
                findingReviewSignal,
                maximumSeverity,
                hardGateCount
            );
        }

        public boolean profileHardGateApplied() {
            return hasBlockingFloor(floorEvaluations);
        }
    }

    public enum BatchDecisionPolicySource {
        WORST_ROW_VERDICT,
        PARTIAL_FAILURE,
        INCOMPLETE_AUDIT,
        BELOW_MINIMUM_SCORE
    }

    public record BatchDecisionProvenance(
        String policySnapshotVersion,
        String policyDigest,
        BigDecimal observedScore,
        BigDecimal minimumScore,
        Verdict inheritedWorstRowVerdict,
        boolean partialFailureActionApplied,
        boolean incompleteAuditActionApplied,
        boolean belowMinimumActionApplied,
        Verdict policyVerdict,
        List<BatchDecisionPolicySource> decisionSources
    ) {

        public BatchDecisionProvenance(
            String policySnapshotVersion,
            String policyDigest,
            BigDecimal observedScore,
            BigDecimal minimumScore,
            Verdict inheritedWorstRowVerdict,
            boolean partialFailureActionApplied,
            boolean incompleteAuditActionApplied,
            boolean belowMinimumActionApplied,
            Verdict policyVerdict
        ) {
            this(
                policySnapshotVersion,
                policyDigest,
                observedScore,
                minimumScore,
                inheritedWorstRowVerdict,
                partialFailureActionApplied,
                incompleteAuditActionApplied,
                belowMinimumActionApplied,
                policyVerdict,
                null
            );
        }

        public BatchDecisionProvenance {
            policySnapshotVersion = required(
                policySnapshotVersion,
                "policySnapshotVersion"
            );
            if (!DECISION_POLICY_SNAPSHOT_VERSION.equals(
                policySnapshotVersion
            )) {
                throw new IllegalArgumentException(
                    "unsupported decision policy snapshot"
                );
            }
            policyDigest = hash(policyDigest, "policyDigest");
            observedScore = optionalFraction(
                observedScore,
                "observedScore"
            );
            minimumScore = fraction(minimumScore, "minimumScore");
            Objects.requireNonNull(
                inheritedWorstRowVerdict,
                "inheritedWorstRowVerdict"
            );
            Objects.requireNonNull(policyVerdict, "policyVerdict");
            LinkedHashSet<BatchDecisionPolicySource> normalizedSources =
                new LinkedHashSet<>();
            normalizedSources.add(
                BatchDecisionPolicySource.WORST_ROW_VERDICT
            );
            if (partialFailureActionApplied) {
                normalizedSources.add(
                    BatchDecisionPolicySource.PARTIAL_FAILURE
                );
            }
            if (incompleteAuditActionApplied) {
                normalizedSources.add(
                    BatchDecisionPolicySource.INCOMPLETE_AUDIT
                );
            }
            if (belowMinimumActionApplied) {
                normalizedSources.add(
                    BatchDecisionPolicySource.BELOW_MINIMUM_SCORE
                );
            }
            boolean expectedBelowMinimum = observedScore != null
                && observedScore.compareTo(minimumScore) < 0;
            boolean batchActionApplied = partialFailureActionApplied
                || incompleteAuditActionApplied
                || belowMinimumActionApplied;
            boolean preservesOrWorsensWorstRow = Verdict.worst(
                inheritedWorstRowVerdict,
                policyVerdict
            ) == policyVerdict;
        if (belowMinimumActionApplied != expectedBelowMinimum
            || !preservesOrWorsensWorstRow
            || (batchActionApplied && policyVerdict == Verdict.PASS)
            || (!batchActionApplied
                && policyVerdict != inheritedWorstRowVerdict)) {
                throw new IllegalArgumentException(
                    "batch decision verdict is inconsistent"
                );
            }
            if (decisionSources != null) {
                List<BatchDecisionPolicySource> suppliedSources =
                    List.copyOf(decisionSources);
                if (suppliedSources.size() != normalizedSources.size()
                    || !normalizedSources.containsAll(suppliedSources)) {
                    throw new IllegalArgumentException(
                        "batch decision sources are inconsistent"
                    );
                }
            }
            decisionSources = List.copyOf(normalizedSources);
        }
    }

    public record ProfiledRowDecision(
        RowDecision decision,
        RowDecisionProvenance provenance
    ) {

        public ProfiledRowDecision {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(provenance, "provenance");
            boolean expectedReviewRequired = provenance.semanticIncomplete()
                || provenance.semanticReviewRequired()
                || provenance.findingRequiresHumanReview()
                || provenance.finalVerdict() == Verdict.REVIEW;
            BigDecimal expectedSoftScore = provenance.observedScore() == null
                ? null
                : provenance.observedScore()
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(3, RoundingMode.HALF_UP);
            if (!Objects.equals(
                    decision.decisionPolicyOutcome(),
                    provenance
                )
                || decision.verdict() != provenance.finalVerdict()
                || decision.maximumSeverity()
                    != provenance.maximumFindingSeverity()
                || decision.requiresHumanReview() != expectedReviewRequired
                || decision.deterministicHardGateCount()
                    != provenance.deterministicCriticalHardGateCount()
                || !decision.thresholdVersion().equals(
                    provenance.policySnapshotVersion()
                )
                || expectedSoftScore != null
                    && decision.softScore().total().compareTo(
                        expectedSoftScore
                    ) != 0) {
                throw new IllegalArgumentException(
                    "profiled row decision is inconsistent"
                );
            }
        }
    }

    public record ProfiledBatchDecision(
        BatchDecision decision,
        BatchDecisionProvenance provenance
    ) {

        public ProfiledBatchDecision {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(provenance, "provenance");
            AuditScoreSnapshot scoreSnapshot = Objects.requireNonNull(
                decision.scoreSnapshot(),
                "profiled batch score snapshot"
            );
            Verdict expectedWorst = decision.blockedRows() > 0
                ? Verdict.BLOCK
                : decision.reviewRows() > 0
                    ? Verdict.REVIEW
                    : decision.warningRows() > 0
                        ? Verdict.WARN
                        : Verdict.PASS;
            boolean expectedIncomplete = scoreSnapshot.state()
                    != PushScoreSnapshotContracts.ScoreState.COMPLETE
                || scoreSnapshot.incompleteRowCount() > 0
                || scoreSnapshot.unavailableRowCount() > 0;
            if (decision.verdict() != provenance.policyVerdict()
                || !decision.thresholdVersion().equals(
                    provenance.policySnapshotVersion()
                )
                || !Objects.equals(
                    scoreSnapshot.score(),
                    provenance.observedScore()
                )
                || expectedWorst != provenance.inheritedWorstRowVerdict()
                || (decision.partialFailureCount() > 0)
                    != provenance.partialFailureActionApplied()
                || expectedIncomplete
                    != provenance.incompleteAuditActionApplied()) {
                throw new IllegalArgumentException(
                    "profiled batch decision is inconsistent"
                );
            }
        }
    }

    /** Backend-authoritative preview using the same formula and policy path. */
    public record PolicyPreview(
        RowScoreSnapshot scoreSnapshot,
        RowDecisionProvenance decisionPolicyOutcome
    ) {

        public PolicyPreview {
            Objects.requireNonNull(scoreSnapshot, "scoreSnapshot");
            Objects.requireNonNull(
                decisionPolicyOutcome,
                "decisionPolicyOutcome"
            );
        }
    }

    public enum ScenarioExecutionState {
        COMPLETED,
        NOT_APPLICABLE,
        NOT_CALLED,
        TIMED_OUT,
        MODEL_ERROR,
        INVALID_RESPONSE,
        CANCELLED
    }

    public record ScenarioEvaluatorCell(
        String evaluatorCode,
        UUID evaluatorVersionId,
        ScenarioExecutionState executionState,
        BigDecimal score
    ) {

        public ScenarioEvaluatorCell {
            evaluatorCode = required(evaluatorCode, "evaluatorCode")
                .toUpperCase(java.util.Locale.ROOT);
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            Objects.requireNonNull(executionState, "executionState");
            if ((executionState == ScenarioExecutionState.COMPLETED)
                != (score != null)) {
                throw new IllegalArgumentException(
                    "only a completed preview cell may carry a score"
                );
            }
            if (score != null
                && (score.compareTo(BigDecimal.ZERO) < 0
                || score.compareTo(BigDecimal.ONE) > 0
                || score.stripTrailingZeros().scale() > 4)) {
                throw new IllegalArgumentException(
                    "preview cell score must be within [0, 1]"
                );
            }
        }
    }

    public record ScenarioSignals(
        boolean semanticIncomplete,
        boolean requiresHumanReview,
        Severity maximumSeverity,
        boolean deterministicCriticalHardGate
    ) {

        public ScenarioSignals {
            if (deterministicCriticalHardGate
                && maximumSeverity != null
                && maximumSeverity != Severity.CRITICAL
                || !deterministicCriticalHardGate
                && maximumSeverity == Severity.CRITICAL) {
                throw new IllegalArgumentException(
                    "deterministic CRITICAL severity and hard gate must coincide"
                );
            }
        }

        public static ScenarioSignals none() {
            return new ScenarioSignals(false, false, null, false);
        }
    }

    public record PolicyScenarioResult(
        RowScoreSnapshot scoreSnapshot,
        ProfiledRowDecision rowDecision,
        List<EvaluatorResultEnvelope> evaluatorResults
    ) {

        public PolicyScenarioResult {
            Objects.requireNonNull(scoreSnapshot, "scoreSnapshot");
            Objects.requireNonNull(rowDecision, "rowDecision");
            evaluatorResults = List.copyOf(Objects.requireNonNull(
                evaluatorResults,
                "evaluatorResults"
            ));
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }

    private static String hash(String value, String name) {
        String normalized = required(value, name).toLowerCase(
            java.util.Locale.ROOT
        );
        if (normalized.length() != 64
            || !normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be SHA-256");
        }
        return normalized;
    }

    private static BigDecimal optionalFraction(
        BigDecimal value,
        String name
    ) {
        return value == null ? null : fraction(value, name);
    }

    private static BigDecimal fraction(BigDecimal value, String name) {
        BigDecimal requiredValue = Objects.requireNonNull(value, name);
        if (requiredValue.compareTo(BigDecimal.ZERO) < 0
            || requiredValue.compareTo(BigDecimal.ONE) > 0
            || requiredValue.stripTrailingZeros().scale() > 12) {
            throw new IllegalArgumentException(
                name + " must be a decimal within [0, 1]"
            );
        }
        return requiredValue;
    }

    private static String machineCode(
        String value,
        String name,
        int maximumLength
    ) {
        String normalized = required(value, name);
        if (normalized.length() > maximumLength
            || !normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    private static List<FloorEvaluation> fired(
        List<FloorEvaluation> floors
    ) {
        return List.copyOf(Objects.requireNonNull(floors, "floors"))
            .stream()
            .filter(value -> value.state().appliesReviewAction())
            .toList();
    }

    private static List<DecisionPolicySource> sources(
        Verdict scoreBandVerdict,
        boolean incomplete,
        List<FloorEvaluation> floors,
        List<ZoneEvaluation> zones
    ) {
        LinkedHashSet<DecisionPolicySource> sources = new LinkedHashSet<>();
        if (scoreBandVerdict != null) {
            sources.add(DecisionPolicySource.SCORE_BAND);
        }
        for (ZoneEvaluation zone : zones) {
            sources.add(switch (zone.scope()) {
                case ROW -> DecisionPolicySource.SCORE_ZONE_RULE;
                case GROUP -> DecisionPolicySource.GROUP_ZONE_RULE;
                case EVALUATOR -> DecisionPolicySource.EVALUATOR_ZONE_RULE;
            });
        }
        if (incomplete) {
            sources.add(DecisionPolicySource.INCOMPLETE_RESULT);
        }
        for (FloorEvaluation floor : fired(floors)) {
            sources.add(floor.scope() == ScoreFloorScope.EVALUATOR
                ? DecisionPolicySource.EVALUATOR_FLOOR
                : DecisionPolicySource.GROUP_FLOOR);
            if (floor.state() == FloorEvaluationState.UNAVAILABLE) {
                sources.add(
                    DecisionPolicySource.FLOOR_OBSERVATION_UNAVAILABLE
                );
            }
            if (floor.state() == FloorEvaluationState.BREACHED
                && floor.hardGate()) {
                sources.add(DecisionPolicySource.PROFILE_HARD_GATE);
            }
        }
        return List.copyOf(sources);
    }

    private static void appendFinalSources(
        LinkedHashSet<DecisionPolicySource> sources,
        boolean semanticIncomplete,
        boolean semanticReviewRequired,
        boolean findingRequiresHumanReview,
        Severity maximumFindingSeverity,
        int deterministicCriticalHardGateCount
    ) {
        if (semanticIncomplete) {
            sources.add(DecisionPolicySource.SEMANTIC_INCOMPLETE);
        }
        if (semanticReviewRequired) {
            sources.add(DecisionPolicySource.SEMANTIC_REVIEW_REQUIRED);
        }
        if (findingRequiresHumanReview) {
            sources.add(
                DecisionPolicySource.FINDING_REQUIRES_HUMAN_REVIEW
            );
        }
        if (maximumFindingSeverity != null) {
            switch (maximumFindingSeverity) {
                case HIGH -> sources.add(
                    DecisionPolicySource.FINDING_SEVERITY_HIGH
                );
                case MEDIUM -> sources.add(
                    DecisionPolicySource.FINDING_SEVERITY_MEDIUM
                );
                case LOW -> sources.add(
                    DecisionPolicySource.FINDING_SEVERITY_LOW
                );
                case INFO, CRITICAL -> {
                    // INFO does not affect verdict; CRITICAL is represented
                    // by the explicit hard gate below.
                }
            }
        }
        if (deterministicCriticalHardGateCount > 0) {
            sources.add(
                DecisionPolicySource.DETERMINISTIC_CRITICAL_HARD_GATE
            );
        }
    }

    private static Verdict expectedFinalVerdict(
        Verdict policyVerdict,
        List<FloorEvaluation> floorEvaluations,
        List<ZoneEvaluation> zoneEvaluations,
        boolean semanticIncomplete,
        boolean semanticReviewRequired,
        boolean findingRequiresHumanReview,
        Severity maximumFindingSeverity,
        int deterministicCriticalHardGateCount
    ) {
        if (deterministicCriticalHardGateCount > 0
            || hasBlockingFloor(floorEvaluations)
            || hasBlockingZone(zoneEvaluations)) {
            return Verdict.BLOCK;
        }
        Verdict expected = policyVerdict;
        if (semanticIncomplete
            || semanticReviewRequired
            || findingRequiresHumanReview
            || maximumFindingSeverity == Severity.HIGH) {
            expected = Verdict.worst(expected, Verdict.REVIEW);
        }
        if (maximumFindingSeverity == Severity.MEDIUM
            || maximumFindingSeverity == Severity.LOW) {
            expected = Verdict.worst(expected, Verdict.WARN);
        }
        return expected;
    }

    private static boolean hasBlockingFloor(List<FloorEvaluation> floors) {
        return List.copyOf(Objects.requireNonNull(floors, "floors")).stream()
            .anyMatch(floor -> floor.hardGate()
                && floor.state() == FloorEvaluationState.BREACHED);
    }

    private static boolean hasBlockingZone(List<ZoneEvaluation> zones) {
        return List.copyOf(Objects.requireNonNull(zones, "zones")).stream()
            .anyMatch(zone -> zone.action() == ScoreZoneAction.BLOCK);
    }

    private static Verdict zoneVerdict(ScoreZoneAction action) {
        return switch (Objects.requireNonNull(action, "action")) {
            case WARN -> Verdict.WARN;
            case REVIEW -> Verdict.REVIEW;
            case BLOCK -> Verdict.BLOCK;
        };
    }
}
