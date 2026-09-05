package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.AuditScoreSnapshot;

import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;

import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;

import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts
    .DecisionPolicyOutcomeSummary;

/**
 * Project-scoped read boundary for score facts and semantic trace bindings.
 */
public interface PushScoreExplanationPort {

    Mono<ScoreAggregate> aggregate(UUID projectId, UUID runId);

    Mono<SemanticAttemptBinding> findAttempt(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        UUID stageAttemptId
    );

    record ScoreAggregate(
        UUID runId,
        UUID projectId,
        String runStatus,
        BigDecimal storedTotalScore,
        String verdict,
        int totalRowCount,
        int partialFailureCount,
        int includedRowCount,
        BigDecimal scoreSum,
        BigDecimal minimumRowScore,
        BigDecimal maximumRowScore,
        Map<String, Integer> verdictCounts,
        Map<String, BigDecimal> dimensionAverages,
        Map<String, BigDecimal> dimensionWeights,
        Map<String, BigDecimal> dimensionContributions,
        String scoreDefinitionVersion,
        String thresholdVersion,
        String hardGatePolicyVersion,
        boolean versionsConsistent,
        int semanticAttemptCount,
        int completedSemanticAttemptCount,
        long inputTokens,
        long outputTokens,
        long latencyMillis,
        ScoreFormulaSnapshot scoreFormula,
        AuditScoreSnapshot numericScoreSnapshot,
        ScoreDecisionPolicySnapshot decisionPolicy,
        DecisionPolicyOutcomeSummary decisionPolicyOutcomeSummary,
        BatchDecisionProvenance batchDecisionPolicyOutcome
    ) {

        public ScoreAggregate {
            verdictCounts = immutableOrdered(verdictCounts);
            dimensionAverages = immutableOrdered(dimensionAverages);
            dimensionWeights = immutableOrdered(dimensionWeights);
            dimensionContributions = immutableOrdered(
                dimensionContributions
            );
            if ((scoreFormula == null) != (numericScoreSnapshot == null)
                || scoreFormula != null
                    && !scoreFormula.formulaDigest().equals(
                        numericScoreSnapshot.formulaDigest()
                    )) {
                throw new IllegalArgumentException(
                    "numeric score explanation lineage is inconsistent"
                );
            }
            if (decisionPolicy != null && scoreFormula == null) {
                throw new IllegalArgumentException(
                    "decision policy explanation requires a numeric formula"
                );
            }
            if (decisionPolicy == null
                && (decisionPolicyOutcomeSummary != null
                || batchDecisionPolicyOutcome != null)) {
                throw new IllegalArgumentException(
                    "persisted row decision policy lineage is inconsistent"
                );
            }
            if (batchDecisionPolicyOutcome != null
                && (!batchDecisionPolicyOutcome.policyDigest().equals(
                    decisionPolicy.policyDigest()
                )
                || !batchDecisionPolicyOutcome.policySnapshotVersion()
                    .equals(decisionPolicy.snapshotVersion()))) {
                throw new IllegalArgumentException(
                    "persisted batch decision policy lineage is inconsistent"
                );
            }
            if (decisionPolicy != null
                && versionsConsistent
                && (decisionPolicyOutcomeSummary == null
                || batchDecisionPolicyOutcome == null)) {
                throw new IllegalArgumentException(
                    "consistent policy explanation requires row and batch "
                        + "provenance"
                );
            }
        }

        public ScoreAggregate(
            UUID runId,
            UUID projectId,
            String runStatus,
            BigDecimal storedTotalScore,
            String verdict,
            int totalRowCount,
            int partialFailureCount,
            int includedRowCount,
            BigDecimal scoreSum,
            BigDecimal minimumRowScore,
            BigDecimal maximumRowScore,
            Map<String, Integer> verdictCounts,
            Map<String, BigDecimal> dimensionAverages,
            Map<String, BigDecimal> dimensionWeights,
            Map<String, BigDecimal> dimensionContributions,
            String scoreDefinitionVersion,
            String thresholdVersion,
            String hardGatePolicyVersion,
            boolean versionsConsistent,
            int semanticAttemptCount,
            int completedSemanticAttemptCount,
            long inputTokens,
            long outputTokens,
            long latencyMillis,
            ScoreFormulaSnapshot scoreFormula,
            AuditScoreSnapshot numericScoreSnapshot
        ) {
            this(
                runId,
                projectId,
                runStatus,
                storedTotalScore,
                verdict,
                totalRowCount,
                partialFailureCount,
                includedRowCount,
                scoreSum,
                minimumRowScore,
                maximumRowScore,
                verdictCounts,
                dimensionAverages,
                dimensionWeights,
                dimensionContributions,
                scoreDefinitionVersion,
                thresholdVersion,
                hardGatePolicyVersion,
                versionsConsistent,
                semanticAttemptCount,
                completedSemanticAttemptCount,
                inputTokens,
                outputTokens,
                latencyMillis,
                scoreFormula,
                numericScoreSnapshot,
                null,
                null,
                null
            );
        }

        public ScoreAggregate(
            UUID runId,
            UUID projectId,
            String runStatus,
            BigDecimal storedTotalScore,
            String verdict,
            int totalRowCount,
            int partialFailureCount,
            int includedRowCount,
            BigDecimal scoreSum,
            BigDecimal minimumRowScore,
            BigDecimal maximumRowScore,
            Map<String, Integer> verdictCounts,
            Map<String, BigDecimal> dimensionAverages,
            Map<String, BigDecimal> dimensionWeights,
            Map<String, BigDecimal> dimensionContributions,
            String scoreDefinitionVersion,
            String thresholdVersion,
            String hardGatePolicyVersion,
            boolean versionsConsistent,
            int semanticAttemptCount,
            int completedSemanticAttemptCount,
            long inputTokens,
            long outputTokens,
            long latencyMillis,
            ScoreFormulaSnapshot scoreFormula,
            AuditScoreSnapshot numericScoreSnapshot,
            ScoreDecisionPolicySnapshot decisionPolicy
        ) {
            this(
                runId,
                projectId,
                runStatus,
                storedTotalScore,
                verdict,
                totalRowCount,
                partialFailureCount,
                includedRowCount,
                scoreSum,
                minimumRowScore,
                maximumRowScore,
                verdictCounts,
                dimensionAverages,
                dimensionWeights,
                dimensionContributions,
                scoreDefinitionVersion,
                thresholdVersion,
                hardGatePolicyVersion,
                versionsConsistent,
                semanticAttemptCount,
                completedSemanticAttemptCount,
                inputTokens,
                outputTokens,
                latencyMillis,
                scoreFormula,
                numericScoreSnapshot,
                decisionPolicy,
                null,
                null
            );
        }

        public ScoreAggregate(
            UUID runId,
            UUID projectId,
            String runStatus,
            BigDecimal storedTotalScore,
            String verdict,
            int totalRowCount,
            int partialFailureCount,
            int includedRowCount,
            BigDecimal scoreSum,
            BigDecimal minimumRowScore,
            BigDecimal maximumRowScore,
            Map<String, Integer> verdictCounts,
            Map<String, BigDecimal> dimensionAverages,
            Map<String, BigDecimal> dimensionWeights,
            Map<String, BigDecimal> dimensionContributions,
            String scoreDefinitionVersion,
            String thresholdVersion,
            String hardGatePolicyVersion,
            boolean versionsConsistent,
            int semanticAttemptCount,
            int completedSemanticAttemptCount,
            long inputTokens,
            long outputTokens,
            long latencyMillis
        ) {
            this(
                runId,
                projectId,
                runStatus,
                storedTotalScore,
                verdict,
                totalRowCount,
                partialFailureCount,
                includedRowCount,
                scoreSum,
                minimumRowScore,
                maximumRowScore,
                verdictCounts,
                dimensionAverages,
                dimensionWeights,
                dimensionContributions,
                scoreDefinitionVersion,
                thresholdVersion,
                hardGatePolicyVersion,
                versionsConsistent,
                semanticAttemptCount,
                completedSemanticAttemptCount,
                inputTokens,
                outputTokens,
                latencyMillis,
                null,
                null,
                null,
                null,
                null
            );
        }

        private static <K, V> Map<K, V> immutableOrdered(Map<K, V> values) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }

    record SemanticAttemptBinding(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        UUID stageAttemptId,
        UUID semanticBatchId,
        UUID semanticRunId,
        String taskType,
        int attemptNumber,
        String status,
        String failureReasonCode,
        UUID semanticExecutionId,
        UUID stageResultId,
        String outputFingerprint,
        String batchStatus,
        Instant retentionDeadline,
        Instant startedAt,
        Instant completedAt
    ) {
    }
}
