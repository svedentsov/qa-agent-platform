package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Project-scoped read boundary for score facts and semantic trace bindings. */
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
            long latencyMillis
    ) {

        public ScoreAggregate {
            verdictCounts = immutableOrdered(verdictCounts);
            dimensionAverages = immutableOrdered(dimensionAverages);
            dimensionWeights = immutableOrdered(dimensionWeights);
            dimensionContributions = immutableOrdered(
                    dimensionContributions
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
