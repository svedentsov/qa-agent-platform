package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .AuditGroupScore;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .AuditRowScore;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayBand;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorContribution;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorAggregation;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .GroupScore;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .GroupAggregation;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreState;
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


import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.AUDIT_SCORE_SNAPSHOT_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.ROW_SCORE_SNAPSHOT_VERSION;

/**
 * Deterministic two-level group aggregation. It never manufactures a score
 * for a missing, invalid or failed evaluator result.
 */
public final class PushNumericScoreFormulaEngine {

    private static final int INTERNAL_SCALE = 12;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private PushNumericScoreFormulaEngine() {
    }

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
        Set<String> expected = formula.definition().evaluatorWeights()
            .stream()
            .map(EvaluatorWeight::evaluatorCode)
            .collect(java.util.stream.Collectors.toSet());
        if (!expected.equals(scores.keySet())) {
            throw new IllegalArgumentException(
                "formula preview scores must cover exact evaluators"
            );
        }
        List<EvaluatorResultEnvelope> results = formula.definition()
            .evaluatorWeights().stream()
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
        Map<String, EvaluatorResultEnvelope> byCode = indexResults(results);
        validateCoverage(formula, byCode);

        Map<String, EvaluatorWeight> weights = new LinkedHashMap<>();
        formula.definition().evaluatorWeights().forEach(binding ->
            weights.put(binding.evaluatorCode(), binding));
        List<EvaluatorResultEnvelope> formulaResults = results.stream()
            .filter(result -> weights.containsKey(result.evaluatorCode()))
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
            .filter(PushNumericScoreFormulaEngine::scored)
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
            .filter(PushNumericScoreFormulaEngine::scored)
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
            contributions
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
                ? result
                : result.withFormulaContribution(contribution);
        }).toList();
    }

    /**
     * Aggregates equal-weight rows while retaining evaluator-cell coverage.
     * A missing row snapshot counts as fully applicable and failed so it
     * cannot disappear from either the score authority or its explanation.
     */
    public static AuditScoreSnapshot calculateAudit(
        ScoreFormulaSnapshot formula,
        List<AuditRowScore> rowScores
    ) {
        Objects.requireNonNull(formula, "formula");
        List<AuditRowScore> rows = List.copyOf(
            Objects.requireNonNull(rowScores, "rowScores")
        );
        if (rows.isEmpty()) {
            throw new IllegalArgumentException(
                "audit formula requires at least one planned row"
            );
        }
        Set<java.util.UUID> rowIds = new HashSet<>();
        for (AuditRowScore row : rows) {
            Objects.requireNonNull(row, "audit row score");
            if (!rowIds.add(row.rowId())) {
                throw new IllegalArgumentException(
                    "audit formula contains duplicate rows"
                );
            }
            validateRowSnapshot(formula, row.scoreSnapshot());
        }
        if (formula.definition().evaluatorWeights().stream()
            .anyMatch(weight -> weight.aggregation()
                != EvaluatorAggregation.AVERAGE)) {
            return calculateAuditWithEvaluatorAggregation(formula, rows);
        }

        BigDecimal rowCount = BigDecimal.valueOf(rows.size());
        BigDecimal applicable = BigDecimal.ZERO;
        BigDecimal completed = BigDecimal.ZERO;
        BigDecimal failed = BigDecimal.ZERO;
        BigDecimal notApplicable = BigDecimal.ZERO;
        BigDecimal scoreTotal = BigDecimal.ZERO;
        int scoredRows = 0;
        int incompleteRows = 0;
        int unavailableRows = 0;
        for (AuditRowScore row : rows) {
            RowScoreSnapshot snapshot = row.scoreSnapshot();
            if (snapshot == null) {
                applicable = applicable.add(BigDecimal.ONE);
                failed = failed.add(BigDecimal.ONE);
                incompleteRows++;
                unavailableRows++;
                continue;
            }
            applicable = applicable.add(snapshot.applicableWeight());
            completed = completed.add(snapshot.completedWeight());
            failed = failed.add(snapshot.failedWeight());
            notApplicable = notApplicable.add(
                snapshot.notApplicableWeight()
            );
            if (snapshot.score() != null) {
                scoreTotal = scoreTotal.add(snapshot.score());
                scoredRows++;
            }
            if (snapshot.state() != ScoreState.COMPLETE) {
                incompleteRows++;
            }
            if (snapshot.state() == ScoreState.UNAVAILABLE) {
                unavailableRows++;
            }
        }

        BigDecimal coverage = applicable.signum() == 0
            ? null
            : divide(completed, applicable);
        boolean suppressScore = failed.signum() > 0
            && formula.definition().missingResultPolicy()
            == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE;
        BigDecimal score = suppressScore || scoredRows == 0
            ? null
            : divide(scoreTotal, BigDecimal.valueOf(scoredRows));
        ScoreState state = state(
            applicable,
            completed,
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

        return new AuditScoreSnapshot(
            AUDIT_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            formula.formulaDigest(),
            state,
            canonical(score),
            canonical(coverage),
            BigDecimal.ONE,
            canonical(divide(applicable, rowCount)),
            canonical(divide(completed, rowCount)),
            canonical(divide(failed, rowCount)),
            canonical(divide(notApplicable, rowCount)),
            displayScore,
            bandCode,
            rows.size(),
            scoredRows,
            incompleteRows,
            unavailableRows,
            auditGroups(formula, rows, rowCount)
        );
    }

    /**
     * Reduces each evaluator across the planned audit rows before applying
     * the existing group aggregation. The default AVERAGE path above is kept
     * byte-for-byte compatible with legacy row snapshots; this branch is
     * needed only when a profile explicitly selects a non-average aggregation
     * for a check.
     */
    private static AuditScoreSnapshot calculateAuditWithEvaluatorAggregation(
        ScoreFormulaSnapshot formula,
        List<AuditRowScore> rows
    ) {
        BigDecimal rowCount = BigDecimal.valueOf(rows.size());
        BigDecimal applicable = BigDecimal.ZERO;
        BigDecimal completed = BigDecimal.ZERO;
        BigDecimal failed = BigDecimal.ZERO;
        BigDecimal notApplicable = BigDecimal.ZERO;
        int scoredRows = 0;
        int incompleteRows = 0;
        int unavailableRows = 0;
        for (AuditRowScore row : rows) {
            RowScoreSnapshot snapshot = row.scoreSnapshot();
            if (snapshot == null) {
                applicable = applicable.add(BigDecimal.ONE);
                failed = failed.add(BigDecimal.ONE);
                incompleteRows++;
                unavailableRows++;
                continue;
            }
            applicable = applicable.add(snapshot.applicableWeight());
            completed = completed.add(snapshot.completedWeight());
            failed = failed.add(snapshot.failedWeight());
            notApplicable = notApplicable.add(snapshot.notApplicableWeight());
            if (snapshot.score() != null) {
                scoredRows++;
            }
            if (snapshot.state() != ScoreState.COMPLETE) {
                incompleteRows++;
            }
            if (snapshot.state() == ScoreState.UNAVAILABLE) {
                unavailableRows++;
            }
        }

        BigDecimal coverage = applicable.signum() == 0
            ? null
            : divide(completed, applicable);
        boolean suppressScore = failed.signum() > 0
            && formula.definition().missingResultPolicy()
            == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE;
        AuditAggregationResult aggregation = aggregateAuditByEvaluator(
            formula,
            rows,
            rowCount
        );
        BigDecimal score = suppressScore || aggregation.score() == null
            ? null
            : aggregation.score();
        ScoreState state = state(
            applicable,
            completed,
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

        return new AuditScoreSnapshot(
            AUDIT_SCORE_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            formula.formulaDigest(),
            state,
            canonical(score),
            canonical(coverage),
            BigDecimal.ONE,
            canonical(divide(applicable, rowCount)),
            canonical(divide(completed, rowCount)),
            canonical(divide(failed, rowCount)),
            canonical(divide(notApplicable, rowCount)),
            displayScore,
            bandCode,
            rows.size(),
            scoredRows,
            incompleteRows,
            unavailableRows,
            aggregation.groups()
        );
    }

    private static AuditAggregationResult aggregateAuditByEvaluator(
        ScoreFormulaSnapshot formula,
        List<AuditRowScore> rows,
        BigDecimal rowCount
    ) {
        Map<String, AuditEvaluatorAccumulator> accumulators =
            new LinkedHashMap<>();
        formula.definition().evaluatorWeights().forEach(binding -> {
            if (accumulators.put(
                binding.evaluatorCode(),
                new AuditEvaluatorAccumulator(
                    binding,
                    isEffectiveParticipant(formula, binding)
                )
            ) != null) {
                throw new IllegalArgumentException(
                    "formula contains duplicate evaluator binding"
                );
            }
        });
        Map<String, Set<java.util.UUID>> scoredRowsByGroup = new HashMap<>();

        for (AuditRowScore row : rows) {
            RowScoreSnapshot snapshot = row.scoreSnapshot();
            if (snapshot == null) {
                accumulators.values().forEach(
                    AuditEvaluatorAccumulator::addMissingRow
                );
                continue;
            }
            Map<String, EvaluatorContribution> contributions =
                indexAuditContributions(snapshot);
            for (EvaluatorWeight binding : formula.definition()
                .evaluatorWeights()) {
                EvaluatorContribution contribution = contributions.get(
                    binding.evaluatorCode()
                );
                if (contribution == null) {
                    throw new IllegalArgumentException(
                        "evaluator aggregation requires every evaluator contribution"
                    );
                }
                if (!binding.evaluatorVersionId().equals(
                    contribution.evaluatorVersionId()
                ) || !Objects.equals(
                    binding.groupId(),
                    contribution.groupId()
                )) {
                    throw new IllegalArgumentException(
                        "evaluator contribution does not match audit formula"
                    );
                }
                accumulators.get(binding.evaluatorCode()).add(contribution);
                if (isEffectiveParticipant(formula, binding)
                    && scored(contribution)) {
                    if (binding.groupId() != null) {
                        scoredRowsByGroup.computeIfAbsent(
                            binding.groupId(),
                            ignored -> new HashSet<>()
                        ).add(row.rowId());
                    }
                }
            }
        }

        Map<String, AuditEvaluatorAggregate> evaluatorAggregates =
            accumulators.entrySet().stream().collect(
                java.util.stream.Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> entry.getValue().snapshot(),
                    (left, right) -> left,
                    LinkedHashMap::new
                )
            );
        List<AuditGroupScore> groups = formula.definition().groups().stream()
            .sorted(Comparator.comparingInt(ScoreGroup::order))
            .map(group -> auditGroupByEvaluator(
                formula,
                group,
                evaluatorAggregates,
                scoredRowsByGroup.getOrDefault(group.groupId(), Set.of()),
                rowCount
            ))
            .toList();
        List<AuditGroupScore> scoredGroups = groups.stream()
            .filter(group -> group.score() != null)
            .toList();
        List<AuditEvaluatorAggregate> scoredStandalone = evaluatorAggregates
            .values().stream()
            .filter(value -> value.binding().groupId() == null)
            .filter(value -> isEffectiveParticipant(
                formula,
                value.binding()
            ))
            .filter(value -> value.score() != null)
            .filter(value -> formula.definition().missingResultPolicy()
                != MissingResultPolicy.NO_SCORE_IF_INCOMPLETE
                || value.failedWeight().signum() == 0)
            .toList();
        BigDecimal effectiveWeight = scoredGroups.stream()
            .map(group -> percent(group.configuredWeight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        effectiveWeight = effectiveWeight.add(scoredStandalone.stream()
            .map(value -> percent(value.binding().weight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal score = effectiveWeight.signum() == 0
            ? null
            : divide(
                scoredGroups.stream()
                    .map(group -> percent(group.configuredWeight())
                        .multiply(group.score()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .add(scoredStandalone.stream()
                        .map(value -> percent(value.binding().weight())
                            .multiply(value.score()))
                        .reduce(BigDecimal.ZERO, BigDecimal::add)),
                effectiveWeight
            );
        return new AuditAggregationResult(canonical(score), groups);
    }

    private static AuditGroupScore auditGroupByEvaluator(
        ScoreFormulaSnapshot formula,
        ScoreGroup group,
        Map<String, AuditEvaluatorAggregate> evaluatorAggregates,
        Set<java.util.UUID> scoredRows,
        BigDecimal rowCount
    ) {
        if (!Boolean.TRUE.equals(group.participatesInCalculation())) {
            return new AuditGroupScore(
                group.groupId(),
                group.weight(),
                null,
                null,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                0
            );
        }
        List<AuditEvaluatorAggregate> members = evaluatorAggregates.values()
            .stream()
            .filter(member -> Objects.equals(
                member.binding().groupId(),
                group.groupId()
            ))
            .filter(member -> Boolean.TRUE.equals(
                member.binding().participatesInCalculation()
            ))
            .toList();
        BigDecimal applicable = members.stream()
            .map(AuditEvaluatorAggregate::applicableWeight)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal completed = members.stream()
            .map(AuditEvaluatorAggregate::completedWeight)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal failed = members.stream()
            .map(AuditEvaluatorAggregate::failedWeight)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal notApplicable = members.stream()
            .map(AuditEvaluatorAggregate::notApplicableWeight)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal coverage = applicable.signum() == 0
            ? null
            : divide(completed, applicable);
        BigDecimal groupScore = aggregateEvaluatorScores(group, members);
        boolean suppress = failed.signum() > 0
            && formula.definition().missingResultPolicy()
            == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE;
        if (suppress) {
            groupScore = null;
        }
        int scoredRowCount = groupScore == null ? 0 : scoredRows.size();
        return new AuditGroupScore(
            group.groupId(),
            group.weight(),
            canonical(groupScore),
            canonical(coverage),
            canonical(divide(applicable, rowCount)),
            canonical(divide(completed, rowCount)),
            canonical(divide(failed, rowCount)),
            canonical(divide(notApplicable, rowCount)),
            scoredRowCount
        );
    }

    private static BigDecimal aggregateEvaluatorScores(
        ScoreGroup group,
        List<AuditEvaluatorAggregate> members
    ) {
        List<AuditEvaluatorAggregate> scored = members.stream()
            .filter(member -> member.score() != null)
            .toList();
        if (scored.isEmpty()) {
            return null;
        }
        return switch (group.aggregation()) {
            case MAXIMUM -> scored.stream()
                .map(AuditEvaluatorAggregate::score)
                .max(BigDecimal::compareTo)
                .orElseThrow();
            case AVERAGE -> {
                BigDecimal numerator = scored.stream()
                    .map(member -> percent(member.binding().weight())
                        .multiply(member.score()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal denominator = scored.stream()
                    .map(member -> percent(member.binding().weight()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                yield divide(numerator, denominator);
            }
            case MINIMUM -> scored.stream()
                .map(AuditEvaluatorAggregate::score)
                .min(BigDecimal::compareTo)
                .orElseThrow();
            case P50 -> percentile(
                scored.stream().map(AuditEvaluatorAggregate::score).toList(),
                0.50
            );
            case P95 -> percentile(
                scored.stream().map(AuditEvaluatorAggregate::score).toList(),
                0.95
            );
            case P99 -> percentile(
                scored.stream().map(AuditEvaluatorAggregate::score).toList(),
                0.99
            );
        };
    }

    /** Uses the project's nearest-rank convention for P50/P95/P99. */
    private static BigDecimal percentile(
        List<BigDecimal> values,
        double percentile
    ) {
        List<BigDecimal> sorted = values.stream()
            .sorted()
            .toList();
        int nearestRank = (int) Math.ceil(percentile * sorted.size());
        int index = Math.max(
            0,
            Math.min(sorted.size() - 1, nearestRank - 1)
        );
        return sorted.get(index);
    }

    private static Map<String, EvaluatorContribution> indexAuditContributions(
        RowScoreSnapshot snapshot
    ) {
        Map<String, EvaluatorContribution> indexed = new LinkedHashMap<>();
        for (EvaluatorContribution contribution : snapshot
            .evaluatorContributions()) {
            if (indexed.put(
                contribution.evaluatorCode(),
                contribution
            ) != null) {
                throw new IllegalArgumentException(
                    "audit snapshot repeats an evaluator contribution"
                );
            }
        }
        return indexed;
    }

    private static boolean scored(EvaluatorContribution contribution) {
        return contribution.applicability() == EvaluatorApplicability.APPLICABLE
            && contribution.executionStatus()
            == EvaluatorExecutionStatus.COMPLETED
            && contribution.rawScore() != null;
    }

    private static List<AuditGroupScore> auditGroups(
        ScoreFormulaSnapshot formula,
        List<AuditRowScore> rows,
        BigDecimal rowCount
    ) {
        return formula.definition().groups().stream()
            .sorted(Comparator.comparingInt(ScoreGroup::order))
            .map(group -> {
                BigDecimal applicable = BigDecimal.ZERO;
                BigDecimal completed = BigDecimal.ZERO;
                BigDecimal failed = BigDecimal.ZERO;
                BigDecimal notApplicable = BigDecimal.ZERO;
                BigDecimal scoreTotal = BigDecimal.ZERO;
                int scored = 0;
                for (AuditRowScore row : rows) {
                    RowScoreSnapshot snapshot = row.scoreSnapshot();
                    if (snapshot == null) {
                        applicable = applicable.add(BigDecimal.ONE);
                        failed = failed.add(BigDecimal.ONE);
                        continue;
                    }
                    GroupScore value = snapshot.groups().stream()
                        .filter(candidate -> candidate.groupId().equals(
                            group.groupId()
                        ))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                            "row formula snapshot omits a score group"
                        ));
                    if (value.configuredWeight() != group.weight()) {
                        throw new IllegalArgumentException(
                            "row score group weight does not match formula"
                        );
                    }
                    applicable = applicable.add(value.applicableWeight());
                    completed = completed.add(value.completedWeight());
                    failed = failed.add(value.failedWeight());
                    notApplicable = notApplicable.add(
                        value.notApplicableWeight()
                    );
                    if (value.score() != null) {
                        scoreTotal = scoreTotal.add(value.score());
                        scored++;
                    }
                }
                BigDecimal groupCoverage = applicable.signum() == 0
                    ? null
                    : divide(completed, applicable);
                boolean suppress = failed.signum() > 0
                    && formula.definition().missingResultPolicy()
                    == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE;
                BigDecimal groupScore = suppress || scored == 0
                    ? null
                    : divide(scoreTotal, BigDecimal.valueOf(scored));
                return new AuditGroupScore(
                    group.groupId(),
                    group.weight(),
                    canonical(groupScore),
                    canonical(groupCoverage),
                    canonical(divide(applicable, rowCount)),
                    canonical(divide(completed, rowCount)),
                    canonical(divide(failed, rowCount)),
                    canonical(divide(notApplicable, rowCount)),
                    scored
                );
            })
            .toList();
    }

    private static void validateRowSnapshot(
        ScoreFormulaSnapshot formula,
        RowScoreSnapshot snapshot
    ) {
        if (snapshot == null) {
            return;
        }
        if (!formula.formulaDigest().equals(snapshot.formulaDigest())
            || !FORMULA_ENGINE_VERSION.equals(snapshot.engineVersion())
            || snapshot.groups().size() != formula.definition().groups().size()
            || snapshot.expectedWeight().compareTo(BigDecimal.ONE) != 0) {
            throw new IllegalArgumentException(
                "row score snapshot does not match audit formula"
            );
        }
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

    private static ScoreState state(
        BigDecimal applicable,
        BigDecimal completed,
        BigDecimal coverage,
        BigDecimal minimumCoverage,
        boolean suppressScore
    ) {
        if (applicable.signum() == 0 || completed.signum() == 0) {
            return ScoreState.UNAVAILABLE;
        }
        if (suppressScore || coverage.compareTo(minimumCoverage) < 0) {
            return ScoreState.INCOMPLETE;
        }
        return ScoreState.COMPLETE;
    }

    private static DisplayBand band(
        ScoreFormulaSnapshot formula,
        BigDecimal score
    ) {
        return formula.definition().displayBands().stream()
            .filter(candidate -> score.compareTo(
                candidate.lowerInclusive()
            ) >= 0)
            .filter(candidate -> score.compareTo(
                candidate.upperExclusive()
            ) < 0 || score.compareTo(BigDecimal.ONE) == 0
                && candidate.upperExclusive().compareTo(BigDecimal.ONE) == 0)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException(
                "score formula display bands do not cover the score"
            ));
    }

    private static Map<String, EvaluatorResultEnvelope> indexResults(
        List<EvaluatorResultEnvelope> results
    ) {
        Map<String, EvaluatorResultEnvelope> indexed = new LinkedHashMap<>();
        for (EvaluatorResultEnvelope result : results) {
            Objects.requireNonNull(result, "evaluator result");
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

    private static ScoreGroup group(
        ScoreFormulaSnapshot formula,
        String groupId
    ) {
        return formula.definition().groups().stream()
            .filter(group -> group.groupId().equals(groupId))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "formula evaluator references an unknown group"
            ));
    }

    private static boolean scored(EvaluatorResultEnvelope result) {
        return result.applicability() == EvaluatorApplicability.APPLICABLE
            && result.executionStatus()
            == EvaluatorExecutionStatus.COMPLETED
            && result.rawScore() != null;
    }

    private static BigDecimal configuredWeight(
        ScoreFormulaSnapshot formula,
        EvaluatorWeight evaluator
    ) {
        if (evaluator.groupId() == null) {
            return percent(evaluator.weight());
        }
        return percent(group(formula, evaluator.groupId()).weight())
            .multiply(percent(evaluator.weight()));
    }

    private static boolean isEffectiveParticipant(
        ScoreFormulaSnapshot formula,
        EvaluatorWeight evaluator
    ) {
        if (!Boolean.TRUE.equals(evaluator.participatesInCalculation())) {
            return false;
        }
        return evaluator.groupId() == null
            || Boolean.TRUE.equals(group(formula, evaluator.groupId())
                .participatesInCalculation());
    }

    private static BigDecimal percent(int value) {
        return BigDecimal.valueOf(value).divide(
            ONE_HUNDRED,
            INTERNAL_SCALE,
            RoundingMode.UNNECESSARY
        );
    }

    private static BigDecimal divide(
        BigDecimal numerator,
        BigDecimal denominator
    ) {
        return numerator.divide(
            denominator,
            INTERNAL_SCALE,
            RoundingMode.HALF_UP
        );
    }

    private static BigDecimal canonical(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.scale() > INTERNAL_SCALE) {
            normalized = normalized.setScale(
                INTERNAL_SCALE,
                RoundingMode.HALF_UP
            ).stripTrailingZeros();
        }
        return normalized;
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

    private record AuditAggregationResult(
        BigDecimal score,
        List<AuditGroupScore> groups
    ) {
    }

    private record AuditEvaluatorAggregate(
        EvaluatorWeight binding,
        BigDecimal score,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight
    ) {
    }

    private static final class AuditEvaluatorAccumulator {

        private final EvaluatorWeight binding;
        private final boolean participatesInCalculation;
        private BigDecimal applicableWeight = BigDecimal.ZERO;
        private BigDecimal completedWeight = BigDecimal.ZERO;
        private BigDecimal notApplicableWeight = BigDecimal.ZERO;
        private final List<BigDecimal> scores = new ArrayList<>();

        private AuditEvaluatorAccumulator(
            EvaluatorWeight binding,
            boolean participatesInCalculation
        ) {
            this.binding = binding;
            this.participatesInCalculation = participatesInCalculation;
        }

        private void addMissingRow() {
            if (!participatesInCalculation) {
                return;
            }
            applicableWeight = applicableWeight.add(
                percent(binding.weight())
            );
        }

        private void add(EvaluatorContribution contribution) {
            if (!participatesInCalculation) {
                return;
            }
            BigDecimal configured = percent(binding.weight());
            if (contribution.applicability()
                == EvaluatorApplicability.NOT_APPLICABLE) {
                notApplicableWeight = notApplicableWeight.add(configured);
                return;
            }
            applicableWeight = applicableWeight.add(configured);
            if (scored(contribution)) {
                completedWeight = completedWeight.add(configured);
                scores.add(contribution.rawScore());
            }
        }

        private AuditEvaluatorAggregate snapshot() {
            BigDecimal score = scores.isEmpty()
                ? null
                : switch (binding.aggregation()) {
                    case MAXIMUM -> scores.stream()
                        .max(BigDecimal::compareTo)
                        .orElseThrow();
                    case AVERAGE -> divide(
                        scores.stream()
                            .reduce(BigDecimal.ZERO, BigDecimal::add),
                        BigDecimal.valueOf(scores.size())
                    );
                    case MINIMUM -> scores.stream()
                        .min(BigDecimal::compareTo)
                        .orElseThrow();
                    case P50 -> percentile(scores, 0.50);
                    case P95 -> percentile(scores, 0.95);
                    case P99 -> percentile(scores, 0.99);
                };
            return new AuditEvaluatorAggregate(
                binding,
                canonical(score),
                canonical(applicableWeight),
                canonical(completedWeight),
                canonical(applicableWeight.subtract(completedWeight)),
                canonical(notApplicableWeight)
            );
        }
    }
}
