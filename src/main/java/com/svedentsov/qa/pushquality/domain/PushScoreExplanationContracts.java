package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreThresholdOperator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only contracts explaining a persisted score and its LLM provenance.
 */
public final class PushScoreExplanationContracts {

    public static final String CONTRACT_VERSION = "push-score-explanation-v1";
    public static final String NUMERIC_CONTRACT_VERSION =
        "push-score-explanation-v2";
    public static final String NUMERIC_BREAKDOWN_VERSION =
        "push-numeric-score-breakdown-v1";

    private PushScoreExplanationContracts() {
    }

    public record ScoreExplanation(
        String contractVersion,
        UUID runId,
        UUID projectId,
        String runStatus,
        BigDecimal totalScore,
        BigDecimal recomputedTotalScore,
        boolean totalsMatch,
        String verdict,
        String formulaCode,
        int roundingScale,
        String roundingMode,
        BigDecimal scoreSum,
        int includedRowCount,
        int excludedRowCount,
        int totalRowCount,
        int partialFailureCount,
        BigDecimal minimumRowScore,
        BigDecimal maximumRowScore,
        List<VerdictBreakdown> verdicts,
        List<DimensionBreakdown> dimensions,
        String scoreDefinitionVersion,
        String thresholdVersion,
        String hardGatePolicyVersion,
        boolean versionsConsistent,
        SemanticUsage semanticUsage,
        boolean llmTraceAccess,
        NumericScoreBreakdown numericScore,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String decisionPolicyVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String decisionPolicyDigest,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        DecisionPolicyOutcomeSummary decisionPolicyOutcomeSummary,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BatchDecisionProvenance batchDecisionPolicyOutcome
    ) {

        public ScoreExplanation(
            String contractVersion,
            UUID runId,
            UUID projectId,
            String runStatus,
            BigDecimal totalScore,
            BigDecimal recomputedTotalScore,
            boolean totalsMatch,
            String verdict,
            String formulaCode,
            int roundingScale,
            String roundingMode,
            BigDecimal scoreSum,
            int includedRowCount,
            int excludedRowCount,
            int totalRowCount,
            int partialFailureCount,
            BigDecimal minimumRowScore,
            BigDecimal maximumRowScore,
            List<VerdictBreakdown> verdicts,
            List<DimensionBreakdown> dimensions,
            String scoreDefinitionVersion,
            String thresholdVersion,
            String hardGatePolicyVersion,
            boolean versionsConsistent,
            SemanticUsage semanticUsage,
            boolean llmTraceAccess,
            NumericScoreBreakdown numericScore,
            String decisionPolicyVersion,
            String decisionPolicyDigest
        ) {
            this(
                contractVersion,
                runId,
                projectId,
                runStatus,
                totalScore,
                recomputedTotalScore,
                totalsMatch,
                verdict,
                formulaCode,
                roundingScale,
                roundingMode,
                scoreSum,
                includedRowCount,
                excludedRowCount,
                totalRowCount,
                partialFailureCount,
                minimumRowScore,
                maximumRowScore,
                verdicts,
                dimensions,
                scoreDefinitionVersion,
                thresholdVersion,
                hardGatePolicyVersion,
                versionsConsistent,
                semanticUsage,
                llmTraceAccess,
                numericScore,
                decisionPolicyVersion,
                decisionPolicyDigest,
                null,
                null
            );
        }

        public ScoreExplanation {
            contractVersion = required(contractVersion, "contractVersion");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            runStatus = required(runStatus, "runStatus");
            verdict = nullable(verdict);
            formulaCode = required(formulaCode, "formulaCode");
            roundingMode = required(roundingMode, "roundingMode");
            if (roundingScale < 0
                || includedRowCount < 0
                || excludedRowCount < 0
                || totalRowCount < 0
                || partialFailureCount < 0
                || includedRowCount + excludedRowCount
                != totalRowCount) {
                throw new IllegalArgumentException(
                    "score explanation counters are invalid"
                );
            }
            verdicts = List.copyOf(verdicts);
            dimensions = List.copyOf(dimensions);
            scoreDefinitionVersion = required(
                scoreDefinitionVersion,
                "scoreDefinitionVersion"
            );
            thresholdVersion = required(
                thresholdVersion,
                "thresholdVersion"
            );
            hardGatePolicyVersion = required(
                hardGatePolicyVersion,
                "hardGatePolicyVersion"
            );
            Objects.requireNonNull(semanticUsage, "semanticUsage");
            if ((NUMERIC_CONTRACT_VERSION.equals(contractVersion))
                != (numericScore != null)) {
                throw new IllegalArgumentException(
                    "numeric score explanation requires the v2 contract"
                );
            }
            if ((decisionPolicyVersion == null)
                != (decisionPolicyDigest == null)) {
                throw new IllegalArgumentException(
                    "decision policy explanation lineage must be complete"
                );
            }
            if (decisionPolicyVersion != null) {
                decisionPolicyVersion = required(
                    decisionPolicyVersion,
                    "decisionPolicyVersion"
                );
                decisionPolicyDigest = hash(
                    decisionPolicyDigest,
                    "decisionPolicyDigest"
                );
            }
            if (decisionPolicyVersion == null
                && (decisionPolicyOutcomeSummary != null
                || batchDecisionPolicyOutcome != null)) {
                throw new IllegalArgumentException(
                    "decision policy summary requires frozen lineage"
                );
            }
            if (batchDecisionPolicyOutcome != null
                && !batchDecisionPolicyOutcome.policyDigest().equals(
                    decisionPolicyDigest
                )) {
                throw new IllegalArgumentException(
                    "batch decision policy lineage is inconsistent"
                );
            }
            if (decisionPolicyVersion != null
                && versionsConsistent
                && (decisionPolicyOutcomeSummary == null
                || batchDecisionPolicyOutcome == null)) {
                throw new IllegalArgumentException(
                    "consistent decision policy explanation requires row "
                        + "and batch provenance"
                );
            }
        }
    }

    /** Bounded run-level rollup of persisted row decision traces. */
    public record DecisionPolicyOutcomeSummary(
        int persistedRowOutcomeCount,
        int firedFloorOccurrenceCount,
        java.util.Map<String, Integer> decisionSourceCounts,
        List<DecisionPolicyFloorBreakdown> firedFloors
    ) {

        public DecisionPolicyOutcomeSummary {
            if (persistedRowOutcomeCount < 0
                || firedFloorOccurrenceCount < 0) {
                throw new IllegalArgumentException(
                    "decision policy summary counts cannot be negative"
                );
            }
            decisionSourceCounts = java.util.Map.copyOf(
                Objects.requireNonNull(
                    decisionSourceCounts,
                    "decisionSourceCounts"
                )
            );
            firedFloors = List.copyOf(Objects.requireNonNull(
                firedFloors,
                "firedFloors"
            ));
            if (decisionSourceCounts.values().stream()
                .anyMatch(value -> value == null || value < 0)
                || firedFloors.stream().mapToInt(
                    DecisionPolicyFloorBreakdown::rowCount
                ).sum() != firedFloorOccurrenceCount) {
                throw new IllegalArgumentException(
                    "decision policy summary is inconsistent"
                );
            }
        }
    }

    public record DecisionPolicyFloorBreakdown(
        String scope,
        String target,
        UUID evaluatorVersionId,
        BigDecimal minimumScore,
        ScoreThresholdOperator operator,
        String action,
        String state,
        boolean advisory,
        boolean hardGate,
        int rowCount,
        BigDecimal minimumObservedScore,
        BigDecimal maximumObservedScore
    ) {

        public DecisionPolicyFloorBreakdown {
            scope = required(scope, "scope");
            target = required(target, "target");
            action = required(action, "action");
            state = required(state, "state");
            Objects.requireNonNull(minimumScore, "minimumScore");
            operator = operator == null
                ? ScoreThresholdOperator.GREATER_THAN_OR_EQUAL
                : operator;
            if (rowCount < 1
                || (minimumObservedScore == null)
                    != (maximumObservedScore == null)
                || minimumObservedScore != null
                    && minimumObservedScore.compareTo(
                        maximumObservedScore
                    ) > 0
                || "GROUP".equals(scope) && evaluatorVersionId != null) {
                throw new IllegalArgumentException(
                    "decision policy floor breakdown is invalid"
                );
            }
        }
    }

    public record NumericScoreBreakdown(
        String breakdownVersion,
        String formulaSchemaVersion,
        String formulaSnapshotVersion,
        String engineVersion,
        String formulaDigest,
        String scoreState,
        BigDecimal score,
        BigDecimal displayScore,
        BigDecimal coverage,
        BigDecimal expectedWeight,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        String bandCode,
        String missingResultPolicy,
        BigDecimal minimumCoverage,
        int totalRowCount,
        int scoredRowCount,
        int incompleteRowCount,
        int unavailableRowCount,
        List<NumericGroupBreakdown> groups
    ) {

        public NumericScoreBreakdown {
            if (!NUMERIC_BREAKDOWN_VERSION.equals(breakdownVersion)) {
                throw new IllegalArgumentException(
                    "unsupported numeric score breakdown"
                );
            }
            formulaSchemaVersion = required(
                formulaSchemaVersion,
                "formulaSchemaVersion"
            );
            formulaSnapshotVersion = required(
                formulaSnapshotVersion,
                "formulaSnapshotVersion"
            );
            engineVersion = required(engineVersion, "engineVersion");
            formulaDigest = required(formulaDigest, "formulaDigest");
            scoreState = required(scoreState, "scoreState");
            bandCode = nullable(bandCode);
            missingResultPolicy = required(
                missingResultPolicy,
                "missingResultPolicy"
            );
            Objects.requireNonNull(minimumCoverage, "minimumCoverage");
            if (totalRowCount < 1
                || scoredRowCount < 0
                || incompleteRowCount < 0
                || unavailableRowCount < 0) {
                throw new IllegalArgumentException(
                    "numeric score counters are invalid"
                );
            }
            groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
        }
    }

    public record NumericGroupBreakdown(
        String groupId,
        String label,
        int configuredWeightPercent,
        BigDecimal effectiveWeight,
        BigDecimal score,
        BigDecimal displayScore,
        BigDecimal weightedContribution,
        BigDecimal coverage,
        BigDecimal applicableWeight,
        BigDecimal completedWeight,
        BigDecimal failedWeight,
        BigDecimal notApplicableWeight,
        int scoredRowCount
    ) {

        public NumericGroupBreakdown {
            groupId = required(groupId, "groupId");
            label = required(label, "label");
            if (configuredWeightPercent < 1
                || configuredWeightPercent > 100
                || scoredRowCount < 0) {
                throw new IllegalArgumentException(
                    "numeric group breakdown is invalid"
                );
            }
        }
    }

    public record VerdictBreakdown(String verdict, int rowCount) {

        public VerdictBreakdown {
            verdict = required(verdict, "verdict");
            if (rowCount < 0) {
                throw new IllegalArgumentException(
                    "verdict rowCount cannot be negative"
                );
            }
        }
    }

    public record DimensionBreakdown(
        String code,
        BigDecimal weightPercent,
        BigDecimal averageScore,
        BigDecimal averageContribution
    ) {

        public DimensionBreakdown {
            code = required(code, "code");
            Objects.requireNonNull(weightPercent, "weightPercent");
        }
    }

    public record SemanticUsage(
        int attemptCount,
        int completedAttemptCount,
        long inputTokens,
        long outputTokens,
        long latencyMillis
    ) {

        public SemanticUsage {
            if (attemptCount < 0
                || completedAttemptCount < 0
                || completedAttemptCount > attemptCount
                || inputTokens < 0
                || outputTokens < 0
                || latencyMillis < 0) {
                throw new IllegalArgumentException(
                    "semantic usage counters are invalid"
                );
            }
        }
    }

    public enum TraceContentState {
        AVAILABLE,
        NOT_PRODUCED,
        EXPIRED,
        UNAVAILABLE
    }

    public record SemanticExchange(
        String contractVersion,
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId,
        UUID stageAttemptId,
        String taskType,
        int attemptNumber,
        String attemptStatus,
        String failureReasonCode,
        Instant startedAt,
        Instant completedAt,
        Instant retentionDeadline,
        TraceContentState requestState,
        String requestReasonCode,
        LlmRequestSnapshot request,
        String llmRequestText,
        TraceContentState responseState,
        String responseReasonCode,
        LlmResponseSnapshot response,
        String llmResponseText,
        String llmResponseUnavailableReason,
        boolean rawProviderResponseStored,
        boolean reasoningStored
    ) {

        public SemanticExchange {
            contractVersion = required(contractVersion, "contractVersion");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(stageAttemptId, "stageAttemptId");
            taskType = required(taskType, "taskType");
            if (attemptNumber < 1) {
                throw new IllegalArgumentException(
                    "attemptNumber must be positive"
                );
            }
            attemptStatus = required(attemptStatus, "attemptStatus");
            failureReasonCode = nullable(failureReasonCode);
            Objects.requireNonNull(startedAt, "startedAt");
            Objects.requireNonNull(retentionDeadline, "retentionDeadline");
            requestState = Objects.requireNonNull(
                requestState,
                "requestState"
            );
            requestReasonCode = nullable(requestReasonCode);
            llmRequestText = exactNullable(llmRequestText);
            responseState = Objects.requireNonNull(
                responseState,
                "responseState"
            );
            responseReasonCode = nullable(responseReasonCode);
            llmResponseText = exactNullable(llmResponseText);
            llmResponseUnavailableReason = nullable(
                llmResponseUnavailableReason
            );
            if ((requestState == TraceContentState.AVAILABLE)
                != (request != null)
                || (responseState == TraceContentState.AVAILABLE)
                != (response != null)
                || (llmResponseText != null
                    && llmResponseUnavailableReason != null)
                || rawProviderResponseStored
                || reasoningStored) {
                throw new IllegalArgumentException(
                    "semantic exchange content policy is invalid"
                );
            }
        }

        @Override
        public String toString() {
            return "SemanticExchange[runId=" + runId
                + ", rowId=" + rowId
                + ", rowEvaluationId=" + rowEvaluationId
                + ", stageAttemptId=" + stageAttemptId
                + ", request=[PRIVATE_TRACE]"
                + ", llmRequestText=[PRIVATE_TRACE]"
                + ", response=[PRIVATE_TRACE]"
                + ", llmResponseText=[PRIVATE_TRACE]]";
        }
    }

    public record LlmMessage(String role, String content) {

        public LlmMessage {
            role = required(role, "role");
            content = Objects.requireNonNull(content, "content");
        }

        @Override
        public String toString() {
            return "LlmMessage[role=" + role + ", content=[PRIVATE]]";
        }
    }

    public record LlmRequestSnapshot(
        String provider,
        String model,
        List<LlmMessage> messages,
        JsonNode body,
        int maximumOutputTokens,
        String responseSchemaName,
        JsonNode responseSchema,
        JsonNode runtimeOptions,
        boolean toolsEnabled,
        boolean providerStorageEnabled,
        String inputDigest,
        String envelopeDigest,
        String securedRequestDigest
    ) {

        public LlmRequestSnapshot {
            provider = required(provider, "provider");
            model = required(model, "model");
            messages = List.copyOf(messages);
            Objects.requireNonNull(body, "body");
            if (messages.size() != 2 || maximumOutputTokens < 1) {
                throw new IllegalArgumentException(
                    "LLM request snapshot is invalid"
                );
            }
            responseSchemaName = required(
                responseSchemaName,
                "responseSchemaName"
            );
            Objects.requireNonNull(responseSchema, "responseSchema");
            Objects.requireNonNull(runtimeOptions, "runtimeOptions");
            inputDigest = hash(inputDigest, "inputDigest");
            envelopeDigest = hash(envelopeDigest, "envelopeDigest");
            securedRequestDigest = hash(
                securedRequestDigest,
                "securedRequestDigest"
            );
        }

        @Override
        public String toString() {
            return "LlmRequestSnapshot[provider=" + provider
                + ", model=" + model
                + ", messages=[PRIVATE]"
                + ", securedRequestDigest=" + securedRequestDigest
                + "]";
        }
    }

    public record LlmResponseSnapshot(
        String representation,
        String schemaVersion,
        JsonNode payload,
        String outputFingerprint
    ) {

        public LlmResponseSnapshot {
            representation = required(representation, "representation");
            schemaVersion = required(schemaVersion, "schemaVersion");
            Objects.requireNonNull(payload, "payload");
            outputFingerprint = hash(
                outputFingerprint,
                "outputFingerprint"
            );
        }

        @Override
        public String toString() {
            return "LlmResponseSnapshot[representation=" + representation
                + ", schemaVersion=" + schemaVersion
                + ", payload=[PRIVATE]"
                + ", outputFingerprint=" + outputFingerprint + "]";
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String exactNullable(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String hash(String value, String field) {
        String normalized = required(value, field);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
