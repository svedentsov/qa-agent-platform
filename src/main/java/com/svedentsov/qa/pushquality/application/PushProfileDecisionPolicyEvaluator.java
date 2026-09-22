package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .FloorEvaluationState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ZoneEvaluation;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .PolicyPreview;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
    .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.GroupScore;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.RowVerdictBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionVerdict;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorRule;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreFloorScope;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreQualityZone;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneAction;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreZoneRule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure interpreter for a frozen, typed score decision policy. Profile-owned
 * hard-gate floors are evaluated here; platform deterministic hard gates are
 * still combined by the aggregator as a separate authority.
 */
public final class PushProfileDecisionPolicyEvaluator {

    /**
     * Decision-policy v1 compatibility rule. The predecessor converted the
     * fraction to percent and rounded that value to scale 3 before applying
     * 65/80. Normalizing only the row-band comparison to fraction scale 5 is
     * exactly equivalent; formula values, contributions and floors stay raw.
     */
    static final int ROW_BAND_COMPARISON_SCALE_V1 = 5;

    private PushProfileDecisionPolicyEvaluator() {
    }

    public static PolicyPreview evaluatePreview(
        ScoreFormulaSnapshot formula,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        List<EvaluatorResultEnvelope> results = List.copyOf(
            Objects.requireNonNull(evaluatorResults, "evaluatorResults")
        );
        RowScoreSnapshot score = PushNumericRowScoreCalculator.calculate(
            Objects.requireNonNull(formula, "formula"),
            results
        );
        return new PolicyPreview(
            score,
            evaluateRow(score, results, decisionPolicy)
        );
    }

    public static RowDecisionProvenance evaluateRow(
        RowScoreSnapshot score,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot snapshot
    ) {
        Objects.requireNonNull(score, "score");
        ScoreDecisionPolicySnapshot policySnapshot = Objects.requireNonNull(
            snapshot,
            "snapshot"
        );
        List<EvaluatorResultEnvelope> results = List.copyOf(
            evaluatorResults == null ? List.of() : evaluatorResults
        );
        Map<String, EvaluatorContribution> contributions = uniqueByCode(
            score.evaluatorContributions(),
            EvaluatorContribution::evaluatorCode,
            "numeric evaluator contribution"
        );
        Map<String, EvaluatorResultEnvelope> resultByCode = uniqueByCode(
            results,
            EvaluatorResultEnvelope::evaluatorCode,
            "evaluator result"
        );
        Map<String, GroupScore> groups = uniqueByCode(
            score.groups(),
            GroupScore::groupId,
            "score group"
        );

        Verdict scoreBandVerdict = score.score() == null
            ? null
            : verdictBand(
                policySnapshot.definition().rowVerdictBands(),
                normalizeRowBandScoreV1(score.score())
            );
        Verdict policyVerdict = scoreBandVerdict == null
            ? Verdict.REVIEW
            : scoreBandVerdict;
        boolean incomplete = score.state() != ScoreState.COMPLETE;
        if (incomplete) {
            policyVerdict = Verdict.worst(policyVerdict, Verdict.REVIEW);
        }

        List<FloorEvaluation> floors = policySnapshot.definition()
            .floorRules().stream()
            .flatMap(rule -> rule.targets().stream()
                // A selected check outside the numeric formula remains
                // executable, but it has no decision effect until its
                // blocking rule is enabled. A scoring target always keeps its
                // normal floor behaviour, even if it shares the technical flag.
                .filter(target -> !rule.allowAdvisory()
                    || rule.hardGate()
                    || contributions.containsKey(target))
                .map(target -> evaluateFloor(
                    rule,
                    target,
                    contributions,
                    resultByCode,
                    groups
                )))
            .toList();
        if (floors.stream().anyMatch(value ->
            value.state() == FloorEvaluationState.BREACHED
                && value.hardGate())) {
            policyVerdict = Verdict.BLOCK;
        } else if (floors.stream().anyMatch(value ->
            value.state().appliesReviewAction())) {
            policyVerdict = Verdict.worst(policyVerdict, Verdict.REVIEW);
        }
        List<ZoneEvaluation> zones = evaluateZones(
            policySnapshot.definition().zoneRules(),
            score
        );
        for (ZoneEvaluation zone : zones) {
            policyVerdict = Verdict.worst(
                policyVerdict,
                zoneVerdict(zone.action())
            );
        }
        return RowDecisionProvenance.fromPolicyEvaluation(
            policySnapshot.snapshotVersion(),
            policySnapshot.policyDigest(),
            score.score(),
            scoreBandVerdict,
            policyVerdict,
            incomplete,
            floors,
            zones
        );
    }

    private static List<ZoneEvaluation> evaluateZones(
        List<ScoreZoneRule> rules,
        RowScoreSnapshot score
    ) {
        if (rules.isEmpty()) {
            return List.of();
        }
        List<ZoneEvaluation> evaluations = new java.util.ArrayList<>();
        for (ScoreZoneRule rule : rules) {
            switch (rule.scope()) {
                case ROW -> addIfMatching(
                    evaluations,
                    rule,
                    rowZoneObservation(score)
                );
                case GROUP -> score.groups().stream()
                    .map(group -> groupZoneObservation(score, group))
                    .forEach(observation -> addIfMatching(
                        evaluations,
                        rule,
                        observation
                    ));
                case EVALUATOR -> score.evaluatorContributions().stream()
                    .map(contribution -> evaluatorZoneObservation(
                        score,
                        contribution
                    ))
                    .forEach(observation -> addIfMatching(
                        evaluations,
                        rule,
                        observation
                    ));
            }
        }
        return List.copyOf(evaluations);
    }

    private static void addIfMatching(
        List<ZoneEvaluation> evaluations,
        ScoreZoneRule rule,
        ZoneObservation observation
    ) {
        if (observation != null && observation.zone() == rule.zone()) {
            evaluations.add(new ZoneEvaluation(
                rule.scope(),
                observation.target(),
                observation.zone(),
                observation.observedScore(),
                rule.action()
            ));
        }
    }

    private static ZoneObservation rowZoneObservation(RowScoreSnapshot score) {
        if (score.state() != ScoreState.COMPLETE || score.score() == null) {
            return null;
        }
        return observation(
            "ROW",
            score.score(),
            score.bandCode(),
            "row score"
        );
    }

    private static ZoneObservation groupZoneObservation(
        RowScoreSnapshot score,
        GroupScore group
    ) {
        if (group.score() == null
            || group.applicableWeight().signum() == 0
            || group.completedWeight().signum() == 0
            || score.evaluatorContributions().stream().noneMatch(
                contribution -> group.groupId().equals(contribution.groupId())
                    && Boolean.TRUE.equals(
                        contribution.participatesInCalculation()
                    )
            )) {
            return null;
        }
        return observation(
            group.groupId(),
            group.score(),
            score.localBandCodes().get("GROUP:" + group.groupId()),
            "group score band"
        );
    }

    private static ZoneObservation evaluatorZoneObservation(
        RowScoreSnapshot score,
        EvaluatorContribution contribution
    ) {
        if (!Boolean.TRUE.equals(contribution.participatesInCalculation())
            || contribution.applicability()
                != EvaluatorApplicability.APPLICABLE
            || contribution.executionStatus()
                != EvaluatorExecutionStatus.COMPLETED
            || contribution.rawScore() == null) {
            return null;
        }
        return observation(
            contribution.evaluatorCode(),
            contribution.rawScore(),
            score.localBandCodes().get(
                "EVALUATOR:" + contribution.evaluatorCode()
            ),
            "evaluator score band"
        );
    }

    private static ZoneObservation observation(
        String target,
        BigDecimal observedScore,
        String bandCode,
        String bandName
    ) {
        if (bandCode == null) {
            throw new IllegalArgumentException(
                bandName + " is missing for an applicable score"
            );
        }
        return new ZoneObservation(
            target,
            observedScore,
            zone(bandCode)
        );
    }

    private static ScoreQualityZone zone(String bandCode) {
        try {
            return ScoreQualityZone.valueOf(bandCode);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                "score band does not use a standard quality zone",
                exception
            );
        }
    }

    private record ZoneObservation(
        String target,
        BigDecimal observedScore,
        ScoreQualityZone zone
    ) {
    }

    public static BatchDecisionProvenance evaluateBatch(
        List<BatchRow> rows,
        int partialFailureCount,
        AuditScoreSnapshot score,
        ScoreDecisionPolicySnapshot snapshot
    ) {
        List<BatchRow> evaluatedRows = List.copyOf(Objects.requireNonNull(
            rows,
            "rows"
        ));
        if (evaluatedRows.isEmpty()) {
            throw new IllegalArgumentException("batch rows are required");
        }
        if (partialFailureCount < 0
            || partialFailureCount > evaluatedRows.size()) {
            throw new IllegalArgumentException(
                "invalid partial failure count"
            );
        }
        AuditScoreSnapshot audit = Objects.requireNonNull(score, "score");
        ScoreDecisionPolicySnapshot policySnapshot = Objects.requireNonNull(
            snapshot,
            "snapshot"
        );
        Verdict inheritedWorst = evaluatedRows.stream()
            .map(BatchRow::verdict)
            .reduce(Verdict.PASS, Verdict::worst);
        boolean partialApplied = partialFailureCount > 0;
        boolean incompleteApplied = audit.state() != ScoreState.COMPLETE
            || audit.incompleteRowCount() > 0
            || audit.unavailableRowCount() > 0;
        var batchPolicy = policySnapshot.definition().batchPolicy();
        BigDecimal minimum = batchPolicy.minimumScore();
        boolean belowMinimum = audit.score() != null
            && audit.score().compareTo(minimum) < 0;
        Verdict verdict = inheritedWorst;
        if (partialApplied) {
            verdict = Verdict.worst(verdict, batchPolicy.partialFailureAction());
        }
        if (incompleteApplied) {
            verdict = Verdict.worst(verdict, batchPolicy.incompleteAuditAction());
        }
        if (belowMinimum) {
            verdict = Verdict.worst(verdict, batchPolicy.belowMinimumAction());
        }
        return new BatchDecisionProvenance(
            policySnapshot.snapshotVersion(),
            policySnapshot.policyDigest(),
            audit.score(),
            minimum,
            inheritedWorst,
            partialApplied,
            incompleteApplied,
            belowMinimum,
            verdict
        );
    }

    private static FloorEvaluation evaluateFloor(
        ScoreFloorRule rule,
        String target,
        Map<String, EvaluatorContribution> contributions,
        Map<String, EvaluatorResultEnvelope> results,
        Map<String, GroupScore> groups
    ) {
        if (rule.scope() == ScoreFloorScope.GROUP) {
            GroupScore group = groups.get(target);
            if (group == null) {
                return floor(rule, target, null, null,
                    FloorEvaluationState.UNAVAILABLE, false);
            }
            if (group.applicableWeight().signum() == 0) {
                return floor(rule, target, null, null,
                    FloorEvaluationState.NOT_APPLICABLE, false);
            }
            if (group.score() == null) {
                return floor(rule, target, null, null,
                    FloorEvaluationState.UNAVAILABLE, false);
            }
            return scoredFloor(rule, target, null, group.score(), false);
        }

        EvaluatorContribution contribution = contributions.get(target);
        if (contribution != null) {
            if (!Boolean.TRUE.equals(
                contribution.participatesInCalculation()
            )) {
                return floor(rule, target, contribution.evaluatorVersionId(),
                    null,
                    FloorEvaluationState.NOT_APPLICABLE, false);
            }
            if (contribution.applicability()
                == EvaluatorApplicability.NOT_APPLICABLE) {
                return floor(rule, target, contribution.evaluatorVersionId(),
                    null,
                    FloorEvaluationState.NOT_APPLICABLE, false);
            }
            if (contribution.executionStatus()
                != EvaluatorExecutionStatus.COMPLETED
                || contribution.rawScore() == null) {
                return floor(rule, target, contribution.evaluatorVersionId(),
                    null,
                    FloorEvaluationState.UNAVAILABLE, false);
            }
            return scoredFloor(
                rule,
                target,
                contribution.evaluatorVersionId(),
                contribution.rawScore(),
                false
            );
        }

        if (!rule.allowAdvisory()) {
            return floor(rule, target, null, null,
                FloorEvaluationState.UNAVAILABLE, false);
        }
        EvaluatorResultEnvelope result = results.get(target);
        if (result == null) {
            return floor(rule, target, null, null,
                FloorEvaluationState.UNAVAILABLE, true);
        }
        if (!result.applicable()
            || result.applicability()
            == EvaluatorApplicability.NOT_APPLICABLE) {
            return floor(rule, target, result.evaluatorVersionId(), null,
                FloorEvaluationState.NOT_APPLICABLE, true);
        }
        if (result.executionStatus() != EvaluatorExecutionStatus.COMPLETED
            || result.rawScore() == null) {
            return floor(rule, target, result.evaluatorVersionId(), null,
                FloorEvaluationState.UNAVAILABLE, true);
        }
        return scoredFloor(
            rule,
            target,
            result.evaluatorVersionId(),
            result.rawScore(),
            true
        );
    }

    private static FloorEvaluation scoredFloor(
        ScoreFloorRule rule,
        String target,
        java.util.UUID evaluatorVersionId,
        BigDecimal observed,
        boolean advisory
    ) {
        FloorEvaluationState state = rule.operator().matches(
            observed,
            rule.minimumScore()
        )
            ? FloorEvaluationState.SATISFIED
            : FloorEvaluationState.BREACHED;
        return floor(
            rule,
            target,
            evaluatorVersionId,
            observed,
            state,
            advisory
        );
    }

    private static FloorEvaluation floor(
        ScoreFloorRule rule,
        String target,
        java.util.UUID evaluatorVersionId,
        BigDecimal observed,
        FloorEvaluationState state,
        boolean advisory
    ) {
        return new FloorEvaluation(
            rule.scope(),
            target,
            evaluatorVersionId,
            rule.minimumScore(),
            rule.operator(),
            observed,
            rule.onBreach(),
            state,
            advisory,
            rule.hardGate()
        );
    }

    private static Verdict verdictBand(
        List<RowVerdictBand> bands,
        BigDecimal score
    ) {
        return bands.stream()
            .filter(band -> score.compareTo(band.minInclusive()) >= 0)
            .filter(band -> band.maxExclusive() != null
                ? score.compareTo(band.maxExclusive()) < 0
                : score.compareTo(band.maxInclusive()) <= 0)
            .findFirst()
            .map(RowVerdictBand::verdict)
            .map(PushProfileDecisionPolicyEvaluator::verdict)
            .orElseThrow(() -> new IllegalArgumentException(
                "row score is outside decision policy bands"
            ));
    }

    private static BigDecimal normalizeRowBandScoreV1(BigDecimal score) {
        return score.setScale(
            ROW_BAND_COMPARISON_SCALE_V1,
            RoundingMode.HALF_UP
        );
    }

    private static Verdict verdict(ScoreDecisionVerdict verdict) {
        return switch (verdict) {
            case REVIEW -> Verdict.REVIEW;
            case WARN -> Verdict.WARN;
            case PASS -> Verdict.PASS;
        };
    }

    private static Verdict zoneVerdict(ScoreZoneAction action) {
        return switch (Objects.requireNonNull(action, "action")) {
            case WARN -> Verdict.WARN;
            case REVIEW -> Verdict.REVIEW;
            case BLOCK -> Verdict.BLOCK;
        };
    }

    private static <T> Map<String, T> uniqueByCode(
        List<T> values,
        java.util.function.Function<T, String> code,
        String label
    ) {
        Map<String, T> result = new LinkedHashMap<>();
        for (T value : values) {
            String key = code.apply(value);
            if (result.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException(label + " is duplicated");
            }
        }
        return Map.copyOf(result);
    }
}
