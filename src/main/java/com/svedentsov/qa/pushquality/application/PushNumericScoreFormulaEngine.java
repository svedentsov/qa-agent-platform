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
    .EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .GroupScore;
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
 * Deterministic two-level weighted mean. It never manufactures a score for a
 * missing, invalid or failed evaluator result.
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
        formulaResults.forEach(result -> byGroup.computeIfAbsent(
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
            ScoreGroup group = group(formula, binding.groupId());
            BigDecimal configured = configuredWeight(group, binding);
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
        BigDecimal effectiveScoreWeight = groupCalculations.stream()
            .filter(calculation -> calculation.score() != null)
            .map(calculation -> percent(calculation.group().weight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal score = suppressScore || effectiveScoreWeight.signum() == 0
            ? null
            : divide(
                groupCalculations.stream()
                    .filter(calculation -> calculation.score() != null)
                    .map(calculation -> percent(
                        calculation.group().weight()
                    ).multiply(calculation.score()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add),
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
        BigDecimal applicable = BigDecimal.ZERO;
        BigDecimal completed = BigDecimal.ZERO;
        BigDecimal notApplicable = BigDecimal.ZERO;
        BigDecimal numerator = BigDecimal.ZERO;
        for (EvaluatorResultEnvelope result : results) {
            BigDecimal configured = percent(
                weights.get(result.evaluatorCode()).weight()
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
                }
            }
        }
        BigDecimal failed = applicable.subtract(completed);
        BigDecimal coverage = applicable.signum() == 0
            ? null
            : divide(completed, applicable);
        BigDecimal score = completed.signum() == 0
            || policy == MissingResultPolicy.NO_SCORE_IF_INCOMPLETE
            && failed.signum() > 0
            ? null
            : divide(numerator, completed);
        return new GroupCalculation(
            group,
            canonical(score),
            canonical(coverage),
            canonical(applicable),
            canonical(completed),
            canonical(failed),
            canonical(notApplicable)
        );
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
            ScoreGroup group = group(formula, binding.groupId());
            BigDecimal configured = configuredWeight(group, binding);
            BigDecimal effective = null;
            BigDecimal weighted = null;
            if (scored(result) && effectiveScoreWeight.signum() > 0) {
                GroupCalculation calculation = calculations.get(
                    binding.groupId()
                );
                if (calculation.score() != null
                    && calculation.completedWeight().signum() > 0) {
                    effective = divide(
                        percent(group.weight()),
                        effectiveScoreWeight
                    ).multiply(divide(
                        percent(binding.weight()),
                        calculation.completedWeight()
                    ));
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
                weighted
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
        // Selected evaluators outside the formula are advisory: they execute
        // and remain visible, but do not affect score or formula coverage.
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
        ScoreGroup group,
        EvaluatorWeight evaluator
    ) {
        return percent(group.weight()).multiply(percent(evaluator.weight()));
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
        BigDecimal notApplicableWeight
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
}
