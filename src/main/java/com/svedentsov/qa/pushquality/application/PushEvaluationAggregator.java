package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationResult;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ProfileEvaluationStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;

/**
 * Single authority for every automatic Push Quality row and batch verdict.
 */
@Service
public final class PushEvaluationAggregator {

    private static final BigDecimal REVIEW_THRESHOLD = BigDecimal.valueOf(65);
    private static final BigDecimal PASS_THRESHOLD = BigDecimal.valueOf(80);

    private final PushSoftScoringAdapter scoring;

    public PushEvaluationAggregator(PushSoftScoringAdapter scoring) {
        this.scoring = scoring;
    }

    public RowDecision aggregateRow(RowInput input) {
        var softScore = scoring.calculate(input.dimensionScores());
        return aggregateRow(
                input,
                softScore,
                REVIEW_THRESHOLD,
                PASS_THRESHOLD
        );
    }

    public RowDecision aggregateProfileRow(
            RowInput input,
            List<ProfileEvaluationResult> profileEvaluations,
            ProfileScorePolicy policy
    ) {
        List<ProfileEvaluationResult> evaluations = List.copyOf(
                profileEvaluations == null
                        ? List.of()
                        : profileEvaluations
        );
        if (evaluations.size() != com.svedentsov.qa.pushquality.domain
                .PushSemanticRubricContracts.SemanticTaskType
                .values().length) {
            throw new IllegalArgumentException(
                    "managed profile evaluation coverage is incomplete"
            );
        }
        Map<String, BigDecimal> scores = new LinkedHashMap<>();
        Map<String, Integer> weights = new LinkedHashMap<>();
        evaluations.forEach(evaluation -> {
            Integer expectedWeight = policy.weights().get(
                    evaluation.taskType()
            );
            if (expectedWeight == null
                    || expectedWeight
                    != evaluation.configuredWeightPercent()) {
                throw new IllegalArgumentException(
                        "profile evaluation weight binding mismatch"
                );
            }
            weights.put(evaluation.code(), expectedWeight);
            if (evaluation.status()
                    == ProfileEvaluationStatus.CALCULATED) {
                scores.put(evaluation.code(), evaluation.score());
            }
        });
        var softScore = scoring.calculateProfile(scores, weights);
        return aggregateRow(
                input,
                softScore,
                BigDecimal.valueOf(policy.rowThreshold()),
                BigDecimal.valueOf(policy.rowThreshold())
        );
    }

    private RowDecision aggregateRow(
            RowInput input,
            com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.SoftScore softScore,
            BigDecimal reviewThreshold,
            BigDecimal passThreshold
    ) {
        List<RuleFinding> findings = input.findings();
        long hardGateCount = findings.stream()
                .filter(RuleFinding::hardGate)
                .filter(finding -> finding.severity() == Severity.CRITICAL)
                .count();
        boolean invalidHardGate = findings.stream()
                .anyMatch(finding -> finding.hardGate()
                        && finding.severity() != Severity.CRITICAL);
        boolean criticalWithoutHardGate = findings.stream()
                .anyMatch(finding -> finding.severity() == Severity.CRITICAL
                        && !finding.hardGate());
        if (invalidHardGate || criticalWithoutHardGate) {
            throw new IllegalArgumentException(
                    "deterministic CRITICAL findings and hard gates must coincide"
            );
        }

        Severity maximumSeverity = findings.stream()
                .map(RuleFinding::severity)
                .max(Comparator.comparingInt(Enum::ordinal))
                .orElse(null);
        boolean requiresReview = input.semanticIncomplete()
                || findings.stream().anyMatch(RuleFinding::requiresHumanReview);

        Verdict verdict;
        if (hardGateCount > 0) {
            verdict = Verdict.BLOCK;
        } else if (input.semanticIncomplete()
                || maximumSeverity == Severity.HIGH
                || requiresReview
                || softScore.total().compareTo(reviewThreshold) < 0) {
            verdict = Verdict.REVIEW;
        } else if (maximumSeverity == Severity.MEDIUM
                || maximumSeverity == Severity.LOW
                || softScore.total().compareTo(passThreshold) < 0) {
            verdict = Verdict.WARN;
        } else {
            verdict = Verdict.PASS;
        }
        return new RowDecision(
                input.rowId(),
                softScore,
                verdict,
                maximumSeverity,
                requiresReview || verdict == Verdict.REVIEW,
                Math.toIntExact(hardGateCount),
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
    }

    public BatchDecision aggregateBatch(BatchInput input) {
        return aggregateBatch(input, 0);
    }

    public BatchDecision aggregateBatch(
            BatchInput input,
            int batchThreshold
    ) {
        if (batchThreshold < 0 || batchThreshold > 100) {
            throw new IllegalArgumentException(
                    "batch threshold must be within [0, 100]"
            );
        }
        Verdict verdict = input.partialFailureCount() > 0
                ? Verdict.REVIEW
                : Verdict.PASS;
        BigDecimal scoreTotal = BigDecimal.ZERO;
        int blocked = 0;
        int review = 0;
        int warning = 0;
        int passed = 0;
        for (BatchRow row : input.rows()) {
            verdict = Verdict.worst(verdict, row.verdict());
            scoreTotal = scoreTotal.add(row.softScore());
            switch (row.verdict()) {
                case BLOCK -> blocked++;
                case REVIEW -> review++;
                case WARN -> warning++;
                case PASS -> passed++;
            }
        }
        BigDecimal totalScore = scoreTotal.divide(
                BigDecimal.valueOf(input.rows().size()),
                3,
                RoundingMode.HALF_UP
        );
        if (totalScore.compareTo(BigDecimal.valueOf(batchThreshold)) < 0) {
            verdict = Verdict.worst(verdict, Verdict.REVIEW);
        }
        return new BatchDecision(
                totalScore,
                verdict,
                input.rows().size(),
                blocked,
                review,
                warning,
                passed,
                input.partialFailureCount(),
                THRESHOLD_VERSION,
                HARD_GATE_POLICY_VERSION
        );
    }
}
