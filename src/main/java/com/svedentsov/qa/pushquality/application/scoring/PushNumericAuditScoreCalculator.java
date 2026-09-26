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

public final class PushNumericAuditScoreCalculator {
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
            .anyMatch(weight -> isEffectivelyEnabled(formula, weight)
                && weight.aggregation() != EvaluatorAggregation.AVERAGE)) {
            return calculateAuditWithEvaluatorAggregation(formula, rows);
        }

        BigDecimal rowCount = BigDecimal.valueOf(rows.size());
        BigDecimal missingRowWeight = expectedApplicableWeight(formula);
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
                applicable = applicable.add(missingRowWeight);
                failed = failed.add(missingRowWeight);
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

        List<AuditGroupScore> auditGroups = auditGroups(
            formula,
            rows,
            rowCount
        );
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
            auditGroups,
            localBandCodes(formula, auditGroups)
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
        BigDecimal missingRowWeight = expectedApplicableWeight(formula);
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
                applicable = applicable.add(missingRowWeight);
                failed = failed.add(missingRowWeight);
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

        List<AuditGroupScore> auditGroups = aggregation.groups();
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
            auditGroups,
            localBandCodes(formula, auditGroups)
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
            if (!isEffectivelyEnabled(formula, binding)) {
                return;
            }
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
                if (!isEffectivelyEnabled(formula, binding)) {
                    continue;
                }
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
            .filter(formula.definition()::isEnabled)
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
            .filter(member -> isEffectiveParticipant(
                formula,
                member.binding()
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
            .filter(formula.definition()::isEnabled)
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
                        BigDecimal missingGroupWeight =
                            expectedGroupApplicableWeight(formula, group);
                        applicable = applicable.add(missingGroupWeight);
                        failed = failed.add(missingGroupWeight);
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
            || snapshot.groups().size() != formula.definition().groups()
                .stream()
                .filter(formula.definition()::isEnabled)
                .count()
            || snapshot.expectedWeight().compareTo(BigDecimal.ONE) != 0) {
            throw new IllegalArgumentException(
                "row score snapshot does not match audit formula"
            );
        }
    }
    private static Map<String, String> localBandCodes(
        ScoreFormulaSnapshot formula,
        List<AuditGroupScore> groups
    ) {
        Map<String, String> codes = new LinkedHashMap<>();
        groups.stream()
            .filter(group -> group.score() != null)
            .forEach(group -> codes.put(
                "GROUP:" + group.groupId(),
                localBandCode(
                    formula,
                    PushScoreFormulaContracts.ScoreBandScope.GROUP,
                    group.groupId(),
                    group.score()
                )
            ));
        return Map.copyOf(codes);
    }
    private static BigDecimal expectedApplicableWeight(
        ScoreFormulaSnapshot formula
    ) {
        return formula.definition().evaluatorWeights().stream()
            .filter(binding -> isEffectiveParticipant(formula, binding))
            .map(binding -> configuredWeight(formula, binding))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal expectedGroupApplicableWeight(
        ScoreFormulaSnapshot formula,
        ScoreGroup group
    ) {
        return formula.definition().evaluatorWeights().stream()
            .filter(binding -> Objects.equals(
                binding.groupId(),
                group.groupId()
            ))
            .filter(binding -> isEffectiveParticipant(formula, binding))
            .map(binding -> percent(binding.weight()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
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
