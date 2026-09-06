package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Safe per-evaluator projection of immutable Push audit lineage.
 */
public final class PushEvaluatorExecutionContracts {

    public static final String CONTRACT_VERSION = "push-evaluator-execution-history-v1";

    private PushEvaluatorExecutionContracts() {
    }

    public enum OutcomeState {
        NO_VIOLATIONS,
        VIOLATIONS_FOUND,
        SCORED,
        INCOMPLETE,
        FAILED,
        CANCELLED
    }

    public record ExecutionSummary(
        UUID projectId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        UUID runId,
        UUID profileId,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID profileFamilyId,
        String profileName,
        int profileVersion,
        String familyCode,
        List<String> mechanisms,
        String runStatus,
        String sourceState,
        OutcomeState outcomeState,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String runVerdict,
        int totalRows,
        int processedRows,
        int findingCount,
        int semanticAttemptCount,
        int inputTokens,
        int outputTokens,
        long latencyMillis,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID latestSemanticAttemptId,
        boolean sharedSemanticTrace,
        Instant startedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant completedAt,
        String runHref,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String resultSchemaVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal averageScore,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal scoreCoverage,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UsageAttributionSummary usageAttribution
    ) {

        public ExecutionSummary(
            UUID projectId,
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            UUID runId,
            UUID profileId,
            UUID profileFamilyId,
            String profileName,
            int profileVersion,
            String familyCode,
            List<String> mechanisms,
            String runStatus,
            String sourceState,
            OutcomeState outcomeState,
            String runVerdict,
            int totalRows,
            int processedRows,
            int findingCount,
            int semanticAttemptCount,
            int inputTokens,
            int outputTokens,
            long latencyMillis,
            UUID latestSemanticAttemptId,
            boolean sharedSemanticTrace,
            Instant startedAt,
            Instant completedAt,
            String runHref
        ) {
            this(
                projectId,
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                runId,
                profileId,
                profileFamilyId,
                profileName,
                profileVersion,
                familyCode,
                mechanisms,
                runStatus,
                sourceState,
                outcomeState,
                runVerdict,
                totalRows,
                processedRows,
                findingCount,
                semanticAttemptCount,
                inputTokens,
                outputTokens,
                latencyMillis,
                latestSemanticAttemptId,
                sharedSemanticTrace,
                startedAt,
                completedAt,
                runHref,
                null,
                null,
                null,
                null
            );
        }

        public ExecutionSummary(
            UUID projectId,
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            UUID runId,
            UUID profileId,
            UUID profileFamilyId,
            String profileName,
            int profileVersion,
            String familyCode,
            List<String> mechanisms,
            String runStatus,
            String sourceState,
            OutcomeState outcomeState,
            String runVerdict,
            int totalRows,
            int processedRows,
            int findingCount,
            int semanticAttemptCount,
            int inputTokens,
            int outputTokens,
            long latencyMillis,
            UUID latestSemanticAttemptId,
            boolean sharedSemanticTrace,
            Instant startedAt,
            Instant completedAt,
            String runHref,
            String resultSchemaVersion,
            BigDecimal averageScore,
            BigDecimal scoreCoverage
        ) {
            this(
                projectId, evaluatorCode, evaluatorVersionId,
                evaluatorVersion, runId, profileId, profileFamilyId,
                profileName, profileVersion, familyCode, mechanisms,
                runStatus, sourceState, outcomeState, runVerdict,
                totalRows, processedRows, findingCount,
                semanticAttemptCount, inputTokens, outputTokens,
                latencyMillis, latestSemanticAttemptId,
                sharedSemanticTrace, startedAt, completedAt, runHref,
                resultSchemaVersion, averageScore, scoreCoverage, null
            );
        }

        public ExecutionSummary {
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1 || profileVersion < 1) {
                throw new IllegalArgumentException(
                    "Evaluator and profile versions must be positive"
                );
            }
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(profileId, "profileId");
            profileName = required(profileName, "profileName");
            familyCode = required(familyCode, "familyCode");
            mechanisms = List.copyOf(mechanisms);
            if (mechanisms.isEmpty()) {
                throw new IllegalArgumentException(
                    "Execution mechanisms cannot be empty"
                );
            }
            runStatus = required(runStatus, "runStatus");
            sourceState = required(sourceState, "sourceState");
            Objects.requireNonNull(outcomeState, "outcomeState");
            if (totalRows < 0 || processedRows < 0 || findingCount < 0
                || semanticAttemptCount < 0 || inputTokens < 0
                || outputTokens < 0 || latencyMillis < 0) {
                throw new IllegalArgumentException(
                    "Execution counters cannot be negative"
                );
            }
            Objects.requireNonNull(startedAt, "startedAt");
            runHref = required(runHref, "runHref");
            if (resultSchemaVersion != null) {
                resultSchemaVersion = required(
                    resultSchemaVersion,
                    "resultSchemaVersion"
                );
            }
            averageScore = optionalFraction(
                averageScore,
                "averageScore"
            );
            scoreCoverage = optionalFraction(
                scoreCoverage,
                "scoreCoverage"
            );
            boolean numeric = "push-evaluator-result-envelope-v2".equals(
                resultSchemaVersion
            );
            if (!numeric && (averageScore != null || scoreCoverage != null)
                || outcomeState == OutcomeState.SCORED
                    && (!numeric || averageScore == null
                        || scoreCoverage == null)) {
                throw new IllegalArgumentException(
                    "Numeric execution history fields are inconsistent"
                );
            }
        }
    }

    public record UsageAttributionSummary(
        CostAttributionStatus status,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal attributedCost,
        List<UsageAttributionLineage> lineage
    ) {

        public UsageAttributionSummary {
            Objects.requireNonNull(status, "status");
            lineage = List.copyOf(Objects.requireNonNull(
                lineage, "lineage"
            ));
            if (attributedCost != null && attributedCost.signum() < 0) {
                throw new IllegalArgumentException(
                    "Attributed cost cannot be negative"
                );
            }
            boolean fullyAttributed = status == CostAttributionStatus.EXACT
                || status == CostAttributionStatus.ALLOCATED;
            if (fullyAttributed != (attributedCost != null)) {
                throw new IllegalArgumentException(
                    "Cost attribution status and value are inconsistent"
                );
            }
        }
    }

    public record UsageAttributionLineage(
        CostAttributionStatus status,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String allocationMethod,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal allocationFraction,
        String provider,
        String model,
        String currency,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID rateCardVersionId,
        int attemptCount,
        BigDecimal inputTokens,
        BigDecimal outputTokens,
        long latencyMillis,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal attributedCost
    ) {

        public UsageAttributionLineage {
            Objects.requireNonNull(status, "status");
            provider = required(provider, "provider");
            model = required(model, "model");
            if (currency == null || !currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException(
                    "Attribution currency is invalid"
                );
            }
            if (attemptCount < 1
                || inputTokens == null || inputTokens.signum() < 0
                || outputTokens == null || outputTokens.signum() < 0
                || latencyMillis < 0
                || attributedCost != null && attributedCost.signum() < 0) {
                throw new IllegalArgumentException(
                    "Usage attribution counters are invalid"
                );
            }
        }
    }

    public record ExecutionPage(
        String contractVersion,
        UUID projectId,
        String evaluatorCode,
        List<ExecutionSummary> items,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String nextCursor,
        int limit
    ) {

        public ExecutionPage {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Execution history contract version is invalid"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = required(evaluatorCode, "evaluatorCode");
            items = List.copyOf(items);
            if (limit < 1 || limit > 100 || items.size() > limit) {
                throw new IllegalArgumentException(
                    "Execution history page is invalid"
                );
            }
        }
    }

    /** Operational outcome without any provider, input, prompt or oracle fields. */
    public record ExecutionResultsSummary(
        UUID projectId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        UUID runId,
        UUID profileId,
        String profileName,
        int profileVersion,
        String familyCode,
        List<String> mechanisms,
        String runStatus,
        String sourceState,
        OutcomeState outcomeState,
        String runVerdict,
        int totalRows,
        int processedRows,
        int findingCount,
        Instant startedAt,
        Instant completedAt,
        String runHref,
        String resultSchemaVersion,
        BigDecimal averageScore,
        BigDecimal scoreCoverage
    ) {
        public static ExecutionResultsSummary from(ExecutionSummary value) {
            return new ExecutionResultsSummary(
                value.projectId(), value.evaluatorCode(), value.evaluatorVersionId(),
                value.evaluatorVersion(), value.runId(), value.profileId(),
                value.profileName(), value.profileVersion(), value.familyCode(),
                value.mechanisms(), value.runStatus(), value.sourceState(),
                value.outcomeState(), value.runVerdict(), value.totalRows(),
                value.processedRows(), value.findingCount(), value.startedAt(),
                value.completedAt(), value.runHref(), value.resultSchemaVersion(),
                value.averageScore(), value.scoreCoverage()
            );
        }
    }

    public record ExecutionResults(
        String contractVersion,
        ExecutionResultsSummary execution,
        List<ExecutionResultRow> rows,
        List<ExecutionAttemptLineage> attemptLineage
    ) {
        public ExecutionResults {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException("Execution results contract version is invalid");
            }
            Objects.requireNonNull(execution, "execution");
            rows = List.copyOf(rows);
            attemptLineage = List.copyOf(attemptLineage);
        }
    }

    public record ExecutionResultRow(
        UUID rowId,
        int rowNumber,
        String sourceState,
        JsonNode result,
        List<ExecutionResultFinding> findings
    ) {
        public ExecutionResultRow {
            Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            sourceState = required(sourceState, "sourceState");
            result = PushEvaluatorResultExportProjection.project(result);
            findings = List.copyOf(findings);
        }

        public static ExecutionResultRow from(ExecutionRow value) {
            return new ExecutionResultRow(
                value.rowId(), value.rowNumber(), value.sourceState(), value.result(),
                value.findings().stream().map(finding -> new ExecutionResultFinding(
                    finding.findingId(), finding.severity(), finding.verificationStatus()
                )).toList()
            );
        }
    }

    public record ExecutionResultFinding(
        UUID findingId,
        String severity,
        String verificationStatus
    ) {
        public ExecutionResultFinding {
            Objects.requireNonNull(findingId, "findingId");
            severity = required(severity, "severity");
            verificationStatus = required(verificationStatus, "verificationStatus");
        }
    }

    /** Membership reserved by the server before execution, not inferred from messages. */
    public record ExecutionAttemptLineage(
        UUID attemptId,
        String status,
        String taskType,
        Instant startedAt,
        Instant completedAt,
        List<ExecutionAttemptMember> members,
        String rowResultLineageStatus,
        String unavailableReason,
        List<ExecutionAttemptSubject> subjects,
        UUID stageResultId
    ) {
        /** Legacy callers have version membership only, never an inferred row. */
        public ExecutionAttemptLineage(UUID attemptId, String status, String taskType,
            Instant startedAt, Instant completedAt, List<ExecutionAttemptMember> members,
            String rowResultLineageStatus, String unavailableReason) {
            this(attemptId, status, taskType, startedAt, completedAt, members,
                rowResultLineageStatus, unavailableReason, List.of(), null);
        }

        public ExecutionAttemptLineage {
            Objects.requireNonNull(attemptId, "attemptId");
            status = required(status, "status");
            taskType = required(taskType, "taskType");
            Objects.requireNonNull(startedAt, "startedAt");
            members = List.copyOf(members);
            if (members.isEmpty() || members.stream().distinct().count() != members.size()) {
                throw new IllegalArgumentException("Attempt members must be nonempty and distinct");
            }
            subjects = List.copyOf(subjects);
            boolean pending = "QUEUED".equals(status) || "RUNNING".equals(status);
            boolean validState = switch (rowResultLineageStatus) {
                case "UNAVAILABLE" -> subjects.isEmpty() && stageResultId == null
                    && "ROW_RESULT_MEMBERS_NOT_PERSISTED".equals(unavailableReason);
                case "SUBJECTS_RECORDED" -> !subjects.isEmpty() && stageResultId == null
                    && (pending ? "RESULT_PENDING" : "RESULT_NOT_PRODUCED").equals(unavailableReason);
                case "RESULTS_RECORDED" -> !subjects.isEmpty() && stageResultId != null && unavailableReason == null;
                default -> false;
            };
            var versionIds = members.stream().map(ExecutionAttemptMember::evaluatorVersionId)
                .collect(java.util.stream.Collectors.toSet());
            if (!validState || subjects.size() > 8
                || subjects.stream().map(ExecutionAttemptSubject::itemRef).distinct().count() != subjects.size()
                || subjects.stream().map(value -> value.rowEvaluationId() + ":" + value.evaluatorVersionId())
                    .distinct().count() != subjects.size()
                || !subjects.isEmpty() && !subjects.stream().map(ExecutionAttemptSubject::evaluatorVersionId)
                    .collect(java.util.stream.Collectors.toSet()).equals(versionIds)) {
                throw new IllegalArgumentException("Exact attempt membership is inconsistent");
            }
        }
    }

    /** Safe coordinates from the pre-call manifest. No input hash, source text or provider payload. */
    public record ExecutionAttemptSubject(UUID rowEvaluationId, UUID rowId, int rowNumber,
        String evaluatorCode, UUID evaluatorVersionId, String itemRef, String sourceState) {
        public ExecutionAttemptSubject {
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
            itemRef = required(itemRef, "itemRef");
            if (rowNumber < 1 || !itemRef.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")
                || !List.of("AVAILABLE", "EXPIRED", "DELETED").contains(sourceState)) {
                throw new IllegalArgumentException("Exact attempt subject is invalid");
            }
        }
    }

    public record ExecutionAttemptMember(UUID evaluatorVersionId) {
        public ExecutionAttemptMember {
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
        }
    }

    public record ExecutionDetail(
        String contractVersion,
        ExecutionSummary execution,
        List<ExecutionRow> rows,
        List<LlmExchange> llmExchanges,
        boolean immutableSourceProjection,
        boolean rawPushIncluded,
        boolean providerPayloadIncluded,
        boolean chainOfThoughtIncluded
    ) {

        public ExecutionDetail {
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Execution detail contract version is invalid"
                );
            }
            Objects.requireNonNull(execution, "execution");
            rows = List.copyOf(rows);
            llmExchanges = List.copyOf(llmExchanges);
            if (!immutableSourceProjection || rawPushIncluded
                || providerPayloadIncluded || chainOfThoughtIncluded) {
                throw new IllegalArgumentException(
                    "Execution detail disclosure is unsafe"
                );
            }
        }
    }

    /**
     * Exact visible messages and final answer; hidden reasoning is excluded.
     */
    public record LlmExchange(
        UUID attemptId,
        String status,
        String taskType,
        String model,
        String promptVersion,
        String llmRequestText,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String llmResponseText,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String unavailableReason,
        int inputTokens,
        int outputTokens,
        long latencyMillis,
        Instant startedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant completedAt
    ) {
        public LlmExchange {
            Objects.requireNonNull(attemptId, "attemptId");
            status = required(status, "status");
            taskType = required(taskType, "taskType");
            model = required(model, "model");
            promptVersion = required(promptVersion, "promptVersion");
            llmRequestText = required(llmRequestText, "llmRequestText");
            if ((llmResponseText == null) == (unavailableReason == null)) {
                throw new IllegalArgumentException(
                    "LLM exchange availability is inconsistent"
                );
            }
            if (llmResponseText != null) {
                llmResponseText = required(
                    llmResponseText,
                    "llmResponseText"
                );
            }
            if (unavailableReason != null) {
                unavailableReason = required(
                    unavailableReason,
                    "unavailableReason"
                );
            }
            if (inputTokens < 0 || outputTokens < 0 || latencyMillis < 0) {
                throw new IllegalArgumentException(
                    "LLM exchange counters cannot be negative"
                );
            }
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    /**
     * Safe row-level input and normalized evaluator output for one run.
     */
    public record ExecutionRow(
        UUID rowId,
        int rowNumber,
        String sourceState,
        JsonNode inputValues,
        JsonNode result,
        List<ExecutionFinding> findings
    ) {

        public ExecutionRow {
            Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            sourceState = required(sourceState, "sourceState");
            inputValues = object(inputValues, "inputValues");
            result = object(result, "result");
            findings = List.copyOf(findings);
        }
    }

    /**
     * Stored evaluator finding without provider payload or hidden reasoning.
     */
    public record ExecutionFinding(
        UUID findingId,
        String severity,
        String verificationStatus,
        JsonNode evidence,
        JsonNode details
    ) {

        public ExecutionFinding {
            Objects.requireNonNull(findingId, "findingId");
            severity = required(severity, "severity");
            verificationStatus = required(
                verificationStatus,
                "verificationStatus"
            );
            evidence = json(evidence);
            details = object(details, "details");
        }
    }

    private static JsonNode object(JsonNode value, String field) {
        Objects.requireNonNull(value, field);
        if (!value.isObject()) {
            throw new IllegalArgumentException(field + " must be an object");
        }
        return value.deepCopy();
    }

    private static JsonNode json(JsonNode value) {
        return value == null ? null : value.deepCopy();
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return normalized;
    }

    private static BigDecimal optionalFraction(
        BigDecimal value,
        String field
    ) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.compareTo(BigDecimal.ZERO) < 0
            || normalized.compareTo(BigDecimal.ONE) > 0
            || Math.max(normalized.scale(), 0) > 6) {
            throw new IllegalArgumentException(
                field + " must be within [0, 1]"
            );
        }
        return normalized;
    }
}
