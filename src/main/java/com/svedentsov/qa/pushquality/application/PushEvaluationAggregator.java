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
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ProfiledBatchDecision;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ProfiledRowDecision;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditRowScore;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreState;
import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;
import com.svedentsov.qa.pushquality.application.scoring.PushNumericAuditScoreCalculator;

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

    private final PushSoftScoringPort scoring;

    public PushEvaluationAggregator(PushSoftScoringPort scoring) {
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
        var softScore = numericSoftScore(snapshot);
        return aggregateRow(
            input,
            softScore,
            REVIEW_THRESHOLD,
            PASS_THRESHOLD,
            snapshot.state() != ScoreState.COMPLETE
        );
    }

    /**
     * Applies the exact profile-owned numeric policy and returns typed runtime
     * provenance. Continuous score bands and floors cannot emit BLOCK.
     */
    public ProfiledRowDecision aggregateNumericEvaluatorRowWithPolicy(
        RowInput input,
        RowScoreSnapshot snapshot,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.score() == null) {
            throw new IllegalArgumentException(
                "numeric row score is unavailable"
            );
        }
        RowDecisionProvenance provenance =
            PushProfileDecisionPolicyEvaluator.evaluateRow(
                snapshot,
                evaluatorResults,
                decisionPolicy
            );
        return policyRowDecision(
            input,
            numericSoftScore(snapshot),
            provenance,
            decisionPolicy
        );
    }

    /** Scenario-preview path for a strict formula with no visible score. */
    public ProfiledRowDecision aggregateUnavailableNumericEvaluatorRowWithPolicy(
        RowInput input,
        RowScoreSnapshot snapshot,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.score() != null) {
            throw new IllegalArgumentException(
                "numeric row score is available"
            );
        }
        RowDecisionProvenance provenance =
            PushProfileDecisionPolicyEvaluator.evaluateRow(
                snapshot,
                evaluatorResults,
                decisionPolicy
            );
        var unavailableScore = new com.svedentsov.qa.pushquality.domain
            .PushEvaluationAggregationContracts.SoftScore(
            BigDecimal.ZERO,
            Map.of(),
            snapshot.engineVersion()
        );
        return policyRowDecision(
            input,
            unavailableScore,
            provenance,
            decisionPolicy
        );
    }

    /**
     * Strict missing-result policies may suppress the provisional numeric
     * score. Keep the deterministic decision/evidence, force REVIEW through
     * the frozen policy and attach its exact lineage.
     */
    public ProfiledRowDecision applyUnavailableNumericPolicy(
        RowDecision deterministicDecision,
        RowScoreSnapshot snapshot,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        return applyUnavailableNumericPolicy(
            deterministicDecision,
            snapshot,
            evaluatorResults,
            decisionPolicy,
            false,
            false,
            deterministicDecision.requiresHumanReview(),
            deterministicDecision.maximumSeverity(),
            deterministicDecision.deterministicHardGateCount()
        );
    }

    public ProfiledRowDecision applyUnavailableNumericPolicy(
        RowInput input,
        RowDecision deterministicDecision,
        RowScoreSnapshot snapshot,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        Objects.requireNonNull(input, "input");
        if (!input.rowId().equals(deterministicDecision.rowId())) {
            throw new IllegalArgumentException(
                "row input and deterministic decision must match"
            );
        }
        RowSignals signals = rowSignals(input.findings());
        return applyUnavailableNumericPolicy(
            deterministicDecision,
            snapshot,
            evaluatorResults,
            decisionPolicy,
            input.semanticIncomplete(),
            input.semanticReviewRequired(),
            signals.findingReviewRequired(),
            signals.maximumSeverity(),
            Math.toIntExact(signals.hardGateCount())
        );
    }

    private ProfiledRowDecision applyUnavailableNumericPolicy(
        RowDecision deterministicDecision,
        RowScoreSnapshot snapshot,
        List<EvaluatorResultEnvelope> evaluatorResults,
        ScoreDecisionPolicySnapshot decisionPolicy,
        boolean semanticIncomplete,
        boolean semanticReviewRequired,
        boolean findingReviewRequired,
        Severity maximumSeverity,
        int hardGateCount
    ) {
        Objects.requireNonNull(deterministicDecision, "deterministicDecision");
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.score() != null) {
            throw new IllegalArgumentException(
                "numeric row score is available"
            );
        }
        RowDecisionProvenance provenance =
            PushProfileDecisionPolicyEvaluator.evaluateRow(
                snapshot,
                evaluatorResults,
                decisionPolicy
            );
        Verdict verdict = Verdict.worst(
            deterministicDecision.verdict(),
            provenance.policyVerdict()
        );
        RowDecisionProvenance finalProvenance = provenance.withFinalDecision(
            verdict,
            semanticIncomplete,
            semanticReviewRequired,
            findingReviewRequired,
            maximumSeverity,
            hardGateCount
        );
        RowDecision decision = new RowDecision(
            deterministicDecision.rowId(),
            deterministicDecision.softScore(),
            verdict,
            deterministicDecision.maximumSeverity(),
            deterministicDecision.requiresHumanReview()
                || verdict == Verdict.REVIEW,
            deterministicDecision.deterministicHardGateCount(),
            decisionPolicy.snapshotVersion(),
            decisionPolicy.definition().platformHardGatePolicyVersion(),
            finalProvenance
        );
        return new ProfiledRowDecision(decision, finalProvenance);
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
        RowSignals signals = rowSignals(input.findings());
        boolean requiresReview = evaluatorReviewRequired
            || input.semanticIncomplete()
            || input.semanticReviewRequired()
            || signals.findingReviewRequired();

        Verdict verdict;
        if (signals.hardGateCount() > 0) {
            verdict = Verdict.BLOCK;
        } else if (input.semanticIncomplete()
            || input.semanticReviewRequired()
            || signals.maximumSeverity() == Severity.HIGH
            || requiresReview
            || softScore.total().compareTo(reviewThreshold) < 0) {
            verdict = Verdict.REVIEW;
        } else if (signals.maximumSeverity() == Severity.MEDIUM
            || signals.maximumSeverity() == Severity.LOW
            || softScore.total().compareTo(passThreshold) < 0) {
            verdict = Verdict.WARN;
        } else {
            verdict = Verdict.PASS;
        }
        return new RowDecision(
            input.rowId(),
            softScore,
            verdict,
            signals.maximumSeverity(),
            requiresReview || verdict == Verdict.REVIEW,
            Math.toIntExact(signals.hardGateCount()),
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
        BatchCalculation calculation = calculateBatch(input);
        Verdict verdict = input.partialFailureCount() > 0
            ? Verdict.REVIEW
            : Verdict.PASS;
        for (BatchRow row : input.rows()) {
            verdict = Verdict.worst(verdict, row.verdict());
        }
        if (calculation.scoreSnapshot() != null
            && calculation.scoreSnapshot().state() != ScoreState.COMPLETE) {
            verdict = Verdict.worst(verdict, Verdict.REVIEW);
        }
        if (calculation.totalScore() != null
            && calculation.totalScore().compareTo(
                BigDecimal.valueOf(batchThreshold)
            ) < 0) {
            verdict = Verdict.worst(verdict, Verdict.REVIEW);
        }
        return batchDecision(
            input,
            calculation,
            verdict,
            THRESHOLD_VERSION,
            HARD_GATE_POLICY_VERSION
        );
    }

    public ProfiledBatchDecision aggregateBatchWithPolicy(
        BatchInput input,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        Objects.requireNonNull(decisionPolicy, "decisionPolicy");
        if (input.scoreFormula() == null) {
            throw new IllegalArgumentException(
                "profile-owned batch policy requires a numeric score formula"
            );
        }
        BatchCalculation calculation = calculateBatch(input);
        var provenance = PushProfileDecisionPolicyEvaluator.evaluateBatch(
            input.rows(),
            input.partialFailureCount(),
            Objects.requireNonNull(
                calculation.scoreSnapshot(),
                "numeric audit score snapshot"
            ),
            decisionPolicy
        );
        BatchDecision decision = batchDecision(
            input,
            calculation,
            provenance.policyVerdict(),
            decisionPolicy.snapshotVersion(),
            decisionPolicy.definition().platformHardGatePolicyVersion()
        );
        return new ProfiledBatchDecision(decision, provenance);
    }

    private static com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.SoftScore numericSoftScore(
        RowScoreSnapshot snapshot
    ) {
        Map<String, BigDecimal> dimensions = new LinkedHashMap<>();
        snapshot.groups().stream()
            .filter(group -> group.score() != null)
            .forEach(group -> dimensions.put(
                group.groupId().toLowerCase(java.util.Locale.ROOT),
                group.score().multiply(BigDecimal.valueOf(100))
            ));
        return new com.svedentsov.qa.pushquality.domain
            .PushEvaluationAggregationContracts.SoftScore(
            Objects.requireNonNull(snapshot.score(), "numeric row score")
                .multiply(BigDecimal.valueOf(100)),
            dimensions,
            snapshot.engineVersion()
        );
    }

    private static ProfiledRowDecision policyRowDecision(
        RowInput input,
        com.svedentsov.qa.pushquality.domain
            .PushEvaluationAggregationContracts.SoftScore softScore,
        RowDecisionProvenance provenance,
        ScoreDecisionPolicySnapshot decisionPolicy
    ) {
        RowSignals signals = rowSignals(input.findings());
        Verdict verdict = provenance.policyVerdict();
        if (signals.hardGateCount() > 0) {
            verdict = Verdict.BLOCK;
        } else {
            if (input.semanticIncomplete()
                || input.semanticReviewRequired()
                || signals.maximumSeverity() == Severity.HIGH
                || signals.findingReviewRequired()) {
                verdict = Verdict.worst(verdict, Verdict.REVIEW);
            }
            if (signals.maximumSeverity() == Severity.MEDIUM
                || signals.maximumSeverity() == Severity.LOW) {
                verdict = Verdict.worst(verdict, Verdict.WARN);
            }
        }
        boolean reviewRequired = input.semanticIncomplete()
            || input.semanticReviewRequired()
            || signals.findingReviewRequired()
            || verdict == Verdict.REVIEW;
        RowDecisionProvenance finalProvenance = provenance.withFinalDecision(
            verdict,
            input.semanticIncomplete(),
            input.semanticReviewRequired(),
            signals.findingReviewRequired(),
            signals.maximumSeverity(),
            Math.toIntExact(signals.hardGateCount())
        );
        RowDecision decision = new RowDecision(
            input.rowId(),
            softScore,
            verdict,
            signals.maximumSeverity(),
            reviewRequired,
            Math.toIntExact(signals.hardGateCount()),
            decisionPolicy.snapshotVersion(),
            decisionPolicy.definition().platformHardGatePolicyVersion(),
            finalProvenance
        );
        return new ProfiledRowDecision(decision, finalProvenance);
    }

    private static RowSignals rowSignals(List<RuleFinding> findings) {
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
        boolean hardGateWithoutEvidence = findings.stream()
            .anyMatch(finding -> finding.hardGate()
                && finding.evidence().isEmpty());
        if (invalidHardGate
            || criticalWithoutHardGate
            || hardGateWithoutEvidence) {
            throw new IllegalArgumentException(
                "deterministic CRITICAL hard gates require exact evidence"
            );
        }
        Severity maximumSeverity = findings.stream()
            .map(RuleFinding::severity)
            .max(Comparator.comparingInt(Enum::ordinal))
            .orElse(null);
        return new RowSignals(
            hardGateCount,
            maximumSeverity,
            findings.stream().anyMatch(RuleFinding::requiresHumanReview)
        );
    }

    private static BatchCalculation calculateBatch(BatchInput input) {
        BigDecimal scoreTotal = BigDecimal.ZERO;
        int blocked = 0;
        int review = 0;
        int warning = 0;
        int passed = 0;
        for (BatchRow row : input.rows()) {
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
            : PushNumericAuditScoreCalculator.calculateAudit(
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
        return new BatchCalculation(
            totalScore,
            scoreSnapshot,
            blocked,
            review,
            warning,
            passed
        );
    }

    private static BatchDecision batchDecision(
        BatchInput input,
        BatchCalculation calculation,
        Verdict verdict,
        String thresholdVersion,
        String hardGatePolicyVersion
    ) {
        return new BatchDecision(
            calculation.totalScore(),
            verdict,
            input.rows().size(),
            calculation.blocked(),
            calculation.review(),
            calculation.warning(),
            calculation.passed(),
            input.partialFailureCount(),
            thresholdVersion,
            hardGatePolicyVersion,
            calculation.scoreSnapshot()
        );
    }

    private record RowSignals(
        long hardGateCount,
        Severity maximumSeverity,
        boolean findingReviewRequired
    ) {
    }

    private record BatchCalculation(
        BigDecimal totalScore,
        AuditScoreSnapshot scoreSnapshot,
        int blocked,
        int review,
        int warning,
        int passed
    ) {
    }
}
