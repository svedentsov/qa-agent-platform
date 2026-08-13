package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowInput;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.RowScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.AuditRowScore;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.AuditScoreSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.ScoreState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
            PASS_THRESHOLD,
            false
        );
    }

    public RowDecision aggregateEvaluatorRow(
        RowInput input,
        List<EvaluatorResultEnvelope> evaluatorResults
    ) {
        return aggregateEvaluatorRow(input, evaluatorResults, null);
    }

    /**
     * Applies the saved generic evaluator score policy. Profiles without a
     * policy keep the platform's default review/pass thresholds for backward
     * compatibility; a saved row threshold is the single release boundary.
     */
    public RowDecision aggregateEvaluatorRow(
        RowInput input,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ProfileScorePolicy policy
    ) {
        List<EvaluatorResultEnvelope> results = List.copyOf(
            evaluatorResults == null
                ? List.of()
                : evaluatorResults
        );
        if (policy != null) {
            Set<String> resultCodes = new HashSet<>();
            boolean duplicate = results.stream().map(
                    EvaluatorResultEnvelope::evaluatorCode
                )
                .anyMatch(code -> !resultCodes.add(code));
            if (duplicate || !resultCodes.equals(policy.weights().keySet())) {
                throw new IllegalArgumentException(
                    "evaluator result coverage must match score policy"
                );
            }
        }
        var softScore = scoring.calculateEvaluators(results);
        BigDecimal reviewThreshold = policy == null
            ? REVIEW_THRESHOLD
            : BigDecimal.valueOf(policy.rowThreshold());
        BigDecimal passThreshold = policy == null
            ? PASS_THRESHOLD
            : BigDecimal.valueOf(policy.rowThreshold());
        boolean evaluatorReviewRequired = results.stream()
            .anyMatch(PushEvaluationAggregator::requiresEvaluatorReview);
        return aggregateRow(
            input,
            softScore,
            reviewThreshold,
            passThreshold,
            evaluatorReviewRequired
        );
    }

    /**
     * Applies an already frozen v2 formula snapshot. A provisional score may
     * remain visible when coverage is incomplete, but it cannot grant an
     * automatic PASS.
     */
    public RowDecision aggregateNumericEvaluatorRow(
        RowInput input,
        RowScoreSnapshot snapshot
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.score() == null) {
            throw new IllegalArgumentException(
                "numeric row score is unavailable"
            );
        }
        Map<String, BigDecimal> dimensions = new LinkedHashMap<>();
        snapshot.groups().stream()
            .filter(group -> group.score() != null)
            .forEach(group -> dimensions.put(
                group.groupId().toLowerCase(java.util.Locale.ROOT),
                group.score().multiply(BigDecimal.valueOf(100))
            ));
        var softScore = new com.svedentsov.qa.pushquality.domain
            .PushEvaluationAggregationContracts.SoftScore(
            snapshot.score().multiply(BigDecimal.valueOf(100)),
            dimensions,
            snapshot.engineVersion()
        );
        return aggregateRow(
            input,
            softScore,
            REVIEW_THRESHOLD,
            PASS_THRESHOLD,
            snapshot.state() != ScoreState.COMPLETE
        );
    }

    /**
     * A configurable threshold may tune non-zero scores, but it cannot turn
     * an applicable violation or missing evaluator result into an automatic
     * pass. Non-applicable evaluations are explicitly excluded.
     */
    static boolean requiresEvaluatorReview(
        EvaluatorResultEnvelope result
    ) {
        return result.applicable()
            && (result.status() != EvaluatorResultStatus.COMPLETED
            || result.score() == null
            || EvaluatorResultEnvelope.RESULT_SCHEMA_VERSION.equals(
            result.resultSchemaVersion()
        ) && result.score().signum() == 0);
    }

    RowDecision requireReview(RowDecision decision) {
        Verdict verdict = Verdict.worst(decision.verdict(), Verdict.REVIEW);
        if (verdict == decision.verdict()
            && decision.requiresHumanReview()) {
            return decision;
        }
        return new RowDecision(
            decision.rowId(),
            decision.softScore(),
            verdict,
            decision.maximumSeverity(),
            true,
            decision.deterministicHardGateCount(),
            decision.thresholdVersion(),
            decision.hardGatePolicyVersion()
        );
    }

    private RowDecision aggregateRow(
        RowInput input,
        com.svedentsov.qa.pushquality.domain
            .PushEvaluationAggregationContracts.SoftScore softScore,
        BigDecimal reviewThreshold,
        BigDecimal passThreshold,
        boolean evaluatorReviewRequired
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
        boolean requiresReview = evaluatorReviewRequired
            || input.semanticIncomplete()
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
        AuditScoreSnapshot scoreSnapshot = input.scoreFormula() == null
            ? null
            : PushNumericScoreFormulaEngine.calculateAudit(
                input.scoreFormula(),
                input.rows().stream()
                    .map(row -> new AuditRowScore(
                        row.rowId(),
                        row.scoreSnapshot()
                    ))
                    .toList()
            );
        BigDecimal totalScore = scoreSnapshot == null
            ? scoreTotal.divide(
                BigDecimal.valueOf(input.rows().size()),
                3,
                RoundingMode.HALF_UP
            )
            : scoreSnapshot.displayScore();
        if (scoreSnapshot != null
            && scoreSnapshot.state() != ScoreState.COMPLETE) {
            verdict = Verdict.worst(verdict, Verdict.REVIEW);
        }
        if (totalScore != null
            && totalScore.compareTo(BigDecimal.valueOf(batchThreshold)) < 0) {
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
            HARD_GATE_POLICY_VERSION,
            scoreSnapshot
        );
    }
}
