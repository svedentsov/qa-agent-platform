package com.svedentsov.qa.pushquality.application.scoring;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditGroupScore;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditRowScore;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.DisplayBand;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.GroupScore;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.GroupAggregation;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreGroup;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;


import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.AUDIT_SCORE_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreFormulaContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
    .PushScoreSnapshotContracts.ROW_SCORE_SNAPSHOT_VERSION;

import static com.svedentsov.qa.pushquality.application.scoring.PushNumericScoreAggregationSupport.*;

public final class PushNumericRowScoreCalculator {
    /**
     * Runs the real formula engine over complete, user-supplied example
     * scores. The exact evaluator-version pins come from the formula itself;
     * missing, additional or out-of-range inputs are rejected.
     */
    public static RowScoreSnapshot calculatePreview(
        ScoreFormulaSnapshot formula,
        Map<String, BigDecimal> evaluatorScores
    ) {
        Objects.requireNonNull(formula, "formula");
        Map<String, BigDecimal> scores = Map.copyOf(
            Objects.requireNonNull(evaluatorScores, "evaluatorScores")
        );
        Map<String, EvaluatorWeight> bindings = formula.definition()
            .evaluatorWeights().stream().collect(
                java.util.stream.Collectors.toMap(
                    EvaluatorWeight::evaluatorCode,
                    binding -> binding,
                    (left, right) -> left,
                    LinkedHashMap::new
                )
            );
        Set<String> expected = bindings.values().stream()
            .filter(binding -> isEffectivelyEnabled(formula, binding))
            .map(EvaluatorWeight::evaluatorCode)
            .collect(java.util.stream.Collectors.toSet());
        Set<String> supplied = scores.keySet().stream()
            .filter(code -> !bindings.containsKey(code)
                || isEffectivelyEnabled(formula, bindings.get(code)))
            .collect(java.util.stream.Collectors.toSet());
        if (!expected.equals(supplied)) {
            throw new IllegalArgumentException(
                "formula preview scores must cover exact evaluators"
            );
        }
        List<EvaluatorResultEnvelope> results = bindings.values().stream()
            .filter(binding -> isEffectivelyEnabled(formula, binding))
            .map(binding -> previewResult(
                binding,
                scores.get(binding.evaluatorCode())
            ))
            .toList();
        return calculate(formula, results);
    }

    private static EvaluatorResultEnvelope previewResult(
        EvaluatorWeight binding,
        BigDecimal value
    ) {
        BigDecimal score = Objects.requireNonNull(
            value,
            "formula preview score"
        );
        if (score.signum() < 0 || score.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(
                "formula preview score must be within [0, 1]"
            );
        }
        return new EvaluatorResultEnvelope(
            binding.evaluatorCode(),
            binding.evaluatorVersionId(),
            1,
            "0".repeat(64),
            "FORMULA_PREVIEW",
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            EvaluatorResultStatus.COMPLETED,
            true,
            EvaluatorResultEnvelope.NUMERIC_RESULT_SCHEMA_VERSION,
            null,
            "EVALUATOR_SCORE_AVAILABLE",
            score.multiply(ONE_HUNDRED),
            null,
            null,
            "BACKEND_FORMULA_PREVIEW",
            score,
            "Formula preview input",
            List.of(),
            "push-evaluator-score-scale-v2",
            EvaluatorApplicability.APPLICABLE,
            EvaluatorExecutionStatus.COMPLETED,
            null,
            null,
            null,
            null
        );
    }

    public static RowScoreSnapshot calculate(
        ScoreFormulaSnapshot formula,
        List<EvaluatorResultEnvelope> evaluatorResults
    ) {
        Objects.requireNonNull(formula, "formula");
        List<EvaluatorResultEnvelope> results = List.copyOf(
            Objects.requireNonNull(evaluatorResults, "evaluatorResults")
        );
        Map<String, EvaluatorResultEnvelope> byCode = indexResults(
            formula,
            results
        );
        validateCoverage(formula, byCode);

        Map<String, EvaluatorWeight> weights = new LinkedHashMap<>();
        formula.definition().evaluatorWeights().forEach(binding ->
            weights.put(binding.evaluatorCode(), binding));
        List<EvaluatorResultEnvelope> formulaResults = results.stream()
            .filter(result -> {
                EvaluatorWeight binding = weights.get(
                    result.evaluatorCode()
                );
                return binding != null
                    && isEffectivelyEnabled(formula, binding);
            })
            .toList();
        Map<String, List<EvaluatorResultEnvelope>> byGroup = new HashMap<>();
        formulaResults.stream()
            .filter(result -> isEffectiveParticipant(
                formula,
                weights.get(result.evaluatorCode())
            ))
            .filter(result -> weights.get(result.evaluatorCode()).groupId()
                != null)
            .forEach(result -> byGroup.computeIfAbsent(
                weights.get(result.evaluatorCode()).groupId(),
                ignored -> new ArrayList<>()
            ).add(result));

        List<GroupCalculation> groupCalculations = formula.definition().groups()
            .stream()
            .filter(formula.definition()::isEnabled)
            .sorted(Comparator.comparingInt(ScoreGroup::order))
            .map(group -> calculateGroup(
                group,
                byGroup.getOrDefault(group.groupId(), List.of()),
                weights,
                formula.definition().missingResultPolicy()
            ))
            .toList();

        BigDecimal expectedWeight = BigDecimal.ONE;
        BigDecimal applicableWeight = BigDecimal.ZERO;
        BigDecimal completedWeight = BigDecimal.ZERO;
        BigDecimal notApplicableWeight = BigDecimal.ZERO;
        for (EvaluatorResultEnvelope result : formulaResults) {
            EvaluatorWeight binding = weights.get(result.evaluatorCode());
            if (!isEffectiveParticipant(formula, binding)) {
                continue;
            }
            BigDecimal configured = configuredWeight(formula, binding);
            if (result.applicability()
                == EvaluatorApplicability.NOT_APPLICABLE) {
                notApplicableWeight = notApplicableWeight.add(configured);
            } else {
                applicableWeight = applicableWeight.add(configured);
                if (scored(result)) {
                    completedWeight = completedWeight.add(configured);
                }
            }
        }
        BigDecimal failedWeight = applicableWeight.subtract(completedWeight);
        BigDecimal coverage = applicableWeight.signum() == 0
            ? null
            : divide(completedWeight, applicableWeight);

        boolean incomplete = failedWeight.signum() > 0;
        boolean suppressScore = incomplete
            && formula.definition().missingResultPolicy()
            == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE;
        BigDecimal groupedEffectiveWeight = groupCalculations.stream()
            .filter(calculation -> calculation.score() != null)
            .map(calculation -> percent(calculation.group().weight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal standaloneEffectiveWeight = formula.definition()
            .evaluatorWeights().stream()
            .filter(binding -> binding.groupId() == null
                && isEffectiveParticipant(formula, binding))
            .map(binding -> byCode.get(binding.evaluatorCode()))
            .filter(PushNumericRowScoreCalculator::scored)
            .map(result -> percent(weights.get(result.evaluatorCode()).weight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal effectiveScoreWeight = groupedEffectiveWeight.add(
            standaloneEffectiveWeight
        );
        BigDecimal groupedNumerator = groupCalculations.stream()
            .filter(calculation -> calculation.score() != null)
            .map(calculation -> percent(calculation.group().weight())
                .multiply(calculation.score()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal standaloneNumerator = formula.definition()
            .evaluatorWeights().stream()
            .filter(binding -> binding.groupId() == null
                && isEffectiveParticipant(formula, binding))
            .map(binding -> byCode.get(binding.evaluatorCode()))
            .filter(PushNumericRowScoreCalculator::scored)
            .map(result -> percent(weights.get(result.evaluatorCode()).weight())
                .multiply(result.rawScore()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal score = suppressScore || effectiveScoreWeight.signum() == 0
            ? null
            : divide(
                groupedNumerator.add(standaloneNumerator),
                effectiveScoreWeight
            );
        ScoreState state = state(
            applicableWeight,
            completedWeight,
            coverage,
            formula.definition().minimumCoverage(),
            suppressScore
        );
        BigDecimal displayScore = score == null
            ? null
            : score.multiply(ONE_HUNDRED).setScale(
                formula.definition().roundingPolicy().displayScale(),
                formula.definition().roundingPolicy().javaMode()
            );
        String bandCode = state == ScoreState.COMPLETE && score != null
            ? band(formula, score).bandCode()
            : null;
        List<EvaluatorContribution> contributions = contributions(
            formulaResults,
            formula,
            weights,
            groupCalculations,
            effectiveScoreWeight
        );
        Map<String, String> localBandCodes = localBandCodes(
            formula,
            groupCalculations,
            formulaResults
        );

        return new RowScoreSnapshot(
            ROW_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            formula.formulaDigest(),
            state,
            score,
            coverage,
            canonical(expectedWeight),
            canonical(applicableWeight),
            canonical(completedWeight),
            canonical(failedWeight),
            canonical(notApplicableWeight),
            canonical(effectiveScoreWeight),
            displayScore,
            bandCode,
            groupCalculations.stream().map(GroupCalculation::snapshot).toList(),
            contributions,
            localBandCodes
        );
    }

    public static List<EvaluatorResultEnvelope> attachContributions(
        List<EvaluatorResultEnvelope> evaluatorResults,
        RowScoreSnapshot snapshot
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        Map<String, EvaluatorContribution> contributions =
            new LinkedHashMap<>();
        snapshot.evaluatorContributions().forEach(contribution -> {
            if (contributions.put(
                contribution.evaluatorCode(),
                contribution
            ) != null) {
                throw new IllegalArgumentException(
                    "formula snapshot repeats an evaluator contribution"
                );
            }
        });
        List<EvaluatorResultEnvelope> results = List.copyOf(
            Objects.requireNonNull(evaluatorResults, "evaluatorResults")
        );
        Set<String> resultCodes = results.stream()
            .map(EvaluatorResultEnvelope::evaluatorCode)
            .collect(java.util.stream.Collectors.toSet());
        if (!resultCodes.containsAll(contributions.keySet())) {
            throw new IllegalArgumentException(
                "formula contributions reference missing evaluator results"
            );
        }
        return results.stream().map(result -> {
            EvaluatorContribution contribution = contributions.get(
                result.evaluatorCode()
            );
            return contribution == null
                ? withoutFormulaContribution(result)
                : result.withFormulaContribution(contribution);
        }).toList();
    }

    private static EvaluatorResultEnvelope withoutFormulaContribution(
        EvaluatorResultEnvelope result
    ) {
        if (result.scoreContribution() == null
            && result.scoreGroupId() == null
            && result.configuredFormulaWeight() == null
            && result.effectiveFormulaWeight() == null
            && result.weightedFormulaContribution() == null) {
            return result;
        }
        return new EvaluatorResultEnvelope(
            result.evaluatorCode(),
            result.evaluatorVersionId(),
            result.evaluatorVersion(),
            result.definitionDigest(),
            result.familyCode(),
            result.taskType(),
            result.status(),
            result.applicable(),
            result.resultSchemaVersion(),
            result.outcomeCode(),
            result.safeSummaryCode(),
            result.score(),
            null,
            result.penaltyContribution(),
            result.decisionAuthority(),
            result.rawScore(),
            result.reason(),
            result.evidence(),
            result.scoreScaleVersion(),
            result.applicability(),
            result.executionStatus(),
            null,
            null,
            null,
            null
        );
    }
    private static GroupCalculation calculateGroup(
        ScoreGroup group,
        List<EvaluatorResultEnvelope> results,
        Map<String, EvaluatorWeight> weights,
        MissingResultPolicy policy
    ) {
        if (!Boolean.TRUE.equals(group.participatesInCalculation())) {
            return new GroupCalculation(
                group,
                null,
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                Set.of()
            );
        }
        BigDecimal applicable = BigDecimal.ZERO;
        BigDecimal completed = BigDecimal.ZERO;
        BigDecimal notApplicable = BigDecimal.ZERO;
        BigDecimal numerator = BigDecimal.ZERO;
        Map<String, BigDecimal> scoredScores = new LinkedHashMap<>();
        for (EvaluatorResultEnvelope result : results) {
            EvaluatorWeight binding = weights.get(result.evaluatorCode());
            if (!Boolean.TRUE.equals(binding.participatesInCalculation())) {
                continue;
            }
            BigDecimal configured = percent(
                binding.weight()
            );
            if (result.applicability()
                == EvaluatorApplicability.NOT_APPLICABLE) {
                notApplicable = notApplicable.add(configured);
            } else {
                applicable = applicable.add(configured);
                if (scored(result)) {
                    completed = completed.add(configured);
                    numerator = numerator.add(
                        configured.multiply(result.rawScore())
                    );
                    scoredScores.put(result.evaluatorCode(), result.rawScore());
                }
            }
        }
        BigDecimal failed = applicable.subtract(completed);
        BigDecimal coverage = applicable.signum() == 0
            ? null
            : divide(completed, applicable);
        AggregatedGroupScore aggregated = aggregateGroupScore(
            group,
            numerator,
            completed,
            scoredScores
        );
        BigDecimal score = aggregated.score() == null
            || policy == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE
            && failed.signum() > 0
            ? null
            : aggregated.score();
        return new GroupCalculation(
            group,
            canonical(score),
            canonical(coverage),
            canonical(applicable),
            canonical(completed),
            canonical(failed),
            canonical(notApplicable),
            aggregated.contributors()
        );
    }

    private static AggregatedGroupScore aggregateGroupScore(
        ScoreGroup group,
        BigDecimal numerator,
        BigDecimal completed,
        Map<String, BigDecimal> scoredScores
    ) {
        if (scoredScores.isEmpty()) {
            return new AggregatedGroupScore(null, Set.of());
        }
        BigDecimal score = switch (group.aggregation()) {
            case MAXIMUM -> scoredScores.values().stream()
                .max(BigDecimal::compareTo)
                .orElseThrow();
            case AVERAGE -> divide(numerator, completed);
            case MINIMUM -> scoredScores.values().stream()
                .min(BigDecimal::compareTo)
                .orElseThrow();
            case P50 -> percentile(scoredScores.values().stream().toList(), 0.50);
            case P95 -> percentile(scoredScores.values().stream().toList(), 0.95);
            case P99 -> percentile(scoredScores.values().stream().toList(), 0.99);
        };
        Set<String> contributors = group.aggregation() == GroupAggregation.AVERAGE
            ? Set.copyOf(scoredScores.keySet())
            : scoredScores.entrySet().stream()
                .filter(entry -> entry.getValue().compareTo(score) == 0)
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return new AggregatedGroupScore(canonical(score), contributors);
    }

    private static List<EvaluatorContribution> contributions(
        List<EvaluatorResultEnvelope> results,
        ScoreFormulaSnapshot formula,
        Map<String, EvaluatorWeight> weights,
        List<GroupCalculation> groups,
        BigDecimal effectiveScoreWeight
    ) {
        Map<String, GroupCalculation> calculations = new HashMap<>();
        groups.forEach(group -> calculations.put(
            group.group().groupId(),
            group
        ));
        return results.stream().map(result -> {
            EvaluatorWeight binding = weights.get(result.evaluatorCode());
            BigDecimal configured = configuredWeight(formula, binding);
            BigDecimal effective = null;
            BigDecimal weighted = null;
            boolean participates = isEffectiveParticipant(formula, binding);
            if (participates && binding.groupId() == null) {
                if (scored(result) && effectiveScoreWeight.signum() > 0) {
                    effective = divide(
                        configured,
                        effectiveScoreWeight
                    );
                    effective = canonical(effective);
                    weighted = canonical(effective.multiply(result.rawScore()));
                }
            } else if (participates && scored(result)
                && effectiveScoreWeight.signum() > 0) {
                ScoreGroup group = group(formula, binding.groupId());
                GroupCalculation calculation = calculations.get(
                    binding.groupId()
                );
                if (calculation.score() != null
                    && calculation.completedWeight().signum() > 0
                    && calculation.scoreContributors().contains(
                        result.evaluatorCode()
                    )) {
                    effective = divide(
                        percent(group.weight()),
                        effectiveScoreWeight
                    );
                    if (group.aggregation() == GroupAggregation.AVERAGE) {
                        effective = effective.multiply(divide(
                            percent(binding.weight()),
                            calculation.completedWeight()
                        ));
                    } else {
                        effective = effective.divide(
                            BigDecimal.valueOf(
                                calculation.scoreContributors().size()
                            ),
                            INTERNAL_SCALE,
                            RoundingMode.HALF_UP
                        );
                    }
                    effective = canonical(effective);
                    weighted = canonical(effective.multiply(result.rawScore()));
                }
            }
            return new EvaluatorContribution(
                result.evaluatorCode(),
                result.evaluatorVersionId(),
                binding.groupId(),
                result.applicability(),
                result.executionStatus(),
                canonical(configured),
                effective,
                result.rawScore(),
                weighted,
                participates
            );
        }).toList();
    }
    private static Map<String, String> localBandCodes(
        ScoreFormulaSnapshot formula,
        List<GroupCalculation> groups,
        List<EvaluatorResultEnvelope> results
    ) {
        Map<String, String> codes = new LinkedHashMap<>();
        groups.stream()
            .filter(group -> group.score() != null)
            .forEach(group -> codes.put(
                "GROUP:" + group.group().groupId(),
                localBandCode(
                    formula,
                    PushScoreFormulaContracts.ScoreBandScope.GROUP,
                    group.group().groupId(),
                    group.score()
                )
            ));
        results.stream()
            .filter(PushNumericRowScoreCalculator::scored)
            .forEach(result -> codes.put(
                "EVALUATOR:" + result.evaluatorCode(),
                localBandCode(
                    formula,
                    PushScoreFormulaContracts.ScoreBandScope.EVALUATOR,
                    result.evaluatorCode(),
                    result.rawScore()
                )
            ));
        return Map.copyOf(codes);
    }
    private static Map<String, EvaluatorResultEnvelope> indexResults(
        ScoreFormulaSnapshot formula,
        List<EvaluatorResultEnvelope> results
    ) {
        Map<String, EvaluatorResultEnvelope> indexed = new LinkedHashMap<>();
        for (EvaluatorResultEnvelope result : results) {
            Objects.requireNonNull(result, "evaluator result");
            EvaluatorWeight binding = formula.definition()
                .evaluatorWeights().stream()
                .filter(candidate -> candidate.evaluatorCode().equals(
                    result.evaluatorCode()
                ))
                .findFirst()
                .orElse(null);
            if (binding != null
                && !isEffectivelyEnabled(formula, binding)) {
                continue;
            }
            if (indexed.put(result.evaluatorCode(), result) != null) {
                throw new IllegalArgumentException(
                    "formula input contains duplicate evaluator results"
                );
            }
        }
        return Map.copyOf(indexed);
    }

    private static void validateCoverage(
        ScoreFormulaSnapshot formula,
        Map<String, EvaluatorResultEnvelope> results
    ) {
        Set<String> expected = new HashSet<>();
        formula.definition().evaluatorWeights().forEach(binding -> {
            if (!expected.add(binding.evaluatorCode())) {
                throw new IllegalArgumentException(
                    "formula contains duplicate evaluator binding"
                );
            }
            if (!isEffectivelyEnabled(formula, binding)) {
                return;
            }
            EvaluatorResultEnvelope result = results.get(
                binding.evaluatorCode()
            );
            if (result == null || !binding.evaluatorVersionId().equals(
                result.evaluatorVersionId()
            )) {
                throw new IllegalArgumentException(
                    "formula evaluator coverage or exact version is invalid"
                );
            }
        });
        // The low-level engine evaluates exactly the supplied formula. A
        // selected evaluator may be a standalone top-level participant and
        // therefore deliberately has no group id.
    }
    private static boolean scored(EvaluatorResultEnvelope result) {
        return result.applicability() == EvaluatorApplicability.APPLICABLE
            && result.executionStatus()
            == EvaluatorExecutionStatus.COMPLETED
            && result.rawScore() != null;
    }
    private record GroupCalculation(
        ScoreGroup group,
        BigDecimal score,
        BigDecimal coverage,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        Set<String> scoreContributors
    ) {

        private GroupScore snapshot() {
            return new GroupScore(
                group.groupId(),
                group.weight(),
                score,
                coverage,
                applicableWeight,
                completedWeight,
                failedWeight,
                notApplicableWeight
            );
        }
    }

    private record AggregatedGroupScore(
        BigDecimal score,
        Set<String> contributors
    ) {
    }

}