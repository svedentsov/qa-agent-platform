package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.RowScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class PushEvaluationAggregationContracts {

    public static final String SCORE_DEFINITION_VERSION = "push-soft-score-v2";
    public static final String THRESHOLD_VERSION = "push-release-thresholds-v4";
    public static final String HARD_GATE_POLICY_VERSION = "push-hard-gates-v1";
    public static final String CLARITY = "clarity";
    public static final String BREVITY = "brevity";
    public static final String TITLE_BODY_CONSISTENCY = "title_body_consistency";
    public static final String TITLE_BODY_COMPLEMENTARITY = "title_body_complementarity";
    public static final String LANGUAGE_STYLE = "language_style";
    public static final String EVALUATOR_SCORE_DEFINITION_VERSION =
        "push-evaluator-average-score-v1";

    private PushEvaluationAggregationContracts() {
    }

    public enum Verdict {
        PASS(0),
        WARN(1),
        REVIEW(2),
        BLOCK(3);

        private final int rank;

        Verdict(int rank) {
            this.rank = rank;
        }

        public static Verdict worst(Verdict left, Verdict right) {
            return left.rank >= right.rank ? left : right;
        }
    }

    public record SoftScore(
        BigDecimal total,
        Map<String, BigDecimal> dimensions,
        String definitionVersion
    ) {

        public SoftScore {
            total = score(total, "total");
            dimensions = Map.copyOf(dimensions == null ? Map.of() : dimensions);
            dimensions.forEach((code, value) -> {
                if (code == null
                    || !code.matches("[a-z][A-Za-z0-9_]{1,79}")) {
                    throw new IllegalArgumentException("invalid soft dimension code");
                }
                score(value, code);
            });
            definitionVersion = required(definitionVersion, "definitionVersion", 80);
        }
    }

    public record RowInput(
        UUID rowId,
        List<RuleFinding> findings,
        Map<String, BigDecimal> dimensionScores,
        boolean semanticIncomplete,
        boolean semanticReviewRequired
    ) {

        public RowInput(
            UUID rowId,
            List<RuleFinding> findings,
            Map<String, BigDecimal> dimensionScores,
            boolean semanticIncomplete
        ) {
            this(
                rowId,
                findings,
                dimensionScores,
                semanticIncomplete,
                false
            );
        }

        public RowInput {
            Objects.requireNonNull(rowId, "rowId");
            findings = List.copyOf(findings == null ? List.of() : findings);
            dimensionScores = Map.copyOf(
                dimensionScores == null ? Map.of() : dimensionScores
            );
        }
    }

    public record RowDecision(
        UUID rowId,
        SoftScore softScore,
        Verdict verdict,
        Severity maximumSeverity,
        boolean requiresHumanReview,
        int deterministicHardGateCount,
        String thresholdVersion,
        String hardGatePolicyVersion,
        RowDecisionProvenance decisionPolicyOutcome
    ) {

        public RowDecision(
            UUID rowId,
            SoftScore softScore,
            Verdict verdict,
            Severity maximumSeverity,
            boolean requiresHumanReview,
            int deterministicHardGateCount,
            String thresholdVersion,
            String hardGatePolicyVersion
        ) {
            this(
                rowId,
                softScore,
                verdict,
                maximumSeverity,
                requiresHumanReview,
                deterministicHardGateCount,
                thresholdVersion,
                hardGatePolicyVersion,
                null
            );
        }

        public RowDecision {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(softScore, "softScore");
            Objects.requireNonNull(verdict, "verdict");
            if (deterministicHardGateCount < 0) {
                throw new IllegalArgumentException("hard gate count must not be negative");
            }
            thresholdVersion = required(thresholdVersion, "thresholdVersion", 80);
            hardGatePolicyVersion = required(
                hardGatePolicyVersion,
                "hardGatePolicyVersion",
                80
            );
            // Policy provenance validates that BLOCK has a fired floor or
            // zone rule. Zone rules are not deterministic/profile hard gates.
            boolean profileRuleBlock = decisionPolicyOutcome != null
                && decisionPolicyOutcome.policyVerdict() == Verdict.BLOCK;
            if ((verdict == Verdict.BLOCK)
                != (deterministicHardGateCount > 0 || profileRuleBlock)) {
                throw new IllegalArgumentException(
                    "automatic BLOCK must be backed by a deterministic hard gate or blocking profile rule"
                );
            }
        }
    }

    public record BatchRow(
        UUID rowId,
        BigDecimal softScore,
        Verdict verdict,
        RowScoreSnapshot scoreSnapshot
    ) {

        public BatchRow {
            Objects.requireNonNull(rowId, "rowId");
            softScore = score(softScore, "softScore");
            Objects.requireNonNull(verdict, "verdict");
        }

        public BatchRow(
            UUID rowId,
            BigDecimal softScore,
            Verdict verdict
        ) {
            this(rowId, softScore, verdict, null);
        }
    }

    public record BatchInput(
        List<BatchRow> rows,
        int partialFailureCount,
        ScoreFormulaSnapshot scoreFormula
    ) {

        public BatchInput {
            rows = List.copyOf(rows == null ? List.of() : rows);
            if (rows.isEmpty()) {
                throw new IllegalArgumentException("batch must contain evaluated rows");
            }
            if (partialFailureCount < 0 || partialFailureCount > rows.size()) {
                throw new IllegalArgumentException("invalid partial failure count");
            }
        }

        public BatchInput(
            List<BatchRow> rows,
            int partialFailureCount
        ) {
            this(rows, partialFailureCount, null);
        }
    }

    public record BatchDecision(
        BigDecimal totalScore,
        Verdict verdict,
        int totalRows,
        int blockedRows,
        int reviewRows,
        int warningRows,
        int passedRows,
        int partialFailureCount,
        String thresholdVersion,
        String hardGatePolicyVersion,
        AuditScoreSnapshot scoreSnapshot
    ) {

        public BatchDecision {
            if (totalScore == null && scoreSnapshot == null) {
                throw new IllegalArgumentException(
                    "legacy batch totalScore is required"
                );
            }
            totalScore = totalScore == null
                ? null
                : score(totalScore, "totalScore");
            Objects.requireNonNull(verdict, "verdict");
            if (totalRows < 1
                || blockedRows < 0
                || reviewRows < 0
                || warningRows < 0
                || passedRows < 0
                || partialFailureCount < 0
                || blockedRows + reviewRows + warningRows + passedRows != totalRows
                || partialFailureCount > totalRows) {
                throw new IllegalArgumentException("invalid batch counts");
            }
            thresholdVersion = required(thresholdVersion, "thresholdVersion", 80);
            hardGatePolicyVersion = required(
                hardGatePolicyVersion,
                "hardGatePolicyVersion",
                80
            );
            if (scoreSnapshot != null
                && ((scoreSnapshot.displayScore() == null)
                    != (totalScore == null)
                || scoreSnapshot.displayScore() != null
                    && scoreSnapshot.displayScore().compareTo(totalScore) != 0)) {
                throw new IllegalArgumentException(
                    "batch total must match numeric audit snapshot"
                );
            }
        }

        public BatchDecision(
            BigDecimal totalScore,
            Verdict verdict,
            int totalRows,
            int blockedRows,
            int reviewRows,
            int warningRows,
            int passedRows,
            int partialFailureCount,
            String thresholdVersion,
            String hardGatePolicyVersion
        ) {
            this(
                totalScore,
                verdict,
                totalRows,
                blockedRows,
                reviewRows,
                warningRows,
                passedRows,
                partialFailureCount,
                thresholdVersion,
                hardGatePolicyVersion,
                null
            );
        }
    }

    private static BigDecimal score(BigDecimal value, String name) {
        if (value == null
            || value.compareTo(BigDecimal.ZERO) < 0
            || value.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(name + " must be between 0 and 100");
        }
        return value.setScale(3, RoundingMode.HALF_UP);
    }

    private static String required(String value, String name, int maximumLength) {
        if (value == null || value.isBlank() || value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return value.trim();
    }
}
