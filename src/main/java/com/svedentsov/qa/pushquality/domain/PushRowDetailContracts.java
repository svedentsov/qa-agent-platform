package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationValidationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Revision-specific, privacy-safe read and review contracts for one push row.
 */
public final class PushRowDetailContracts {

    private PushRowDetailContracts() {
    }

    public enum EvaluationTrigger {
        BATCH_INITIAL,
        BATCH_CHILD,
        FULL_RESCORE,
        SAME_CONTENT,
        EDITED_CONTENT
    }

    public enum SemanticCachePolicy {
        ALLOW_REUSE,
        BYPASS
    }

    public enum CacheStatus {
        MISS,
        REUSED,
        BYPASSED
    }

    public enum DetailSourceState {
        AVAILABLE,
        EXPIRED
    }

    public enum DetailContentVisibility {
        FULL,
        MASKED,
        EXPIRED
    }

    public enum DetailReviewState {
        OPEN,
        NOT_REQUIRED,
        APPROVED,
        REJECTED,
        OVERRIDDEN
    }

    public enum FindingResolution {
        OPEN,
        ACCEPTED,
        DISMISSED
    }

    public enum ReviewAction {
        ACCEPT_FINDING,
        DISMISS_FINDING,
        APPROVE_ROW,
        BLOCK_ROW
    }

    public record RowDetailSnapshot(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID parentRowEvaluationId,
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            UUID contentArtifactRunId,
            UUID contentArtifactId,
            int revisionNumber,
            EvaluationTrigger trigger,
            RowEvaluationStatus evaluationStatus,
            boolean contributesToBatchVerdict,
            long rowVersion,
            long reviewVersion,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            UUID semanticExecutionRef,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String platform,
            String provider,
            String providerProfileVersion,
            ProviderLimitProfile providerLimits,
            SourceState sourceState,
            ContentVisibility storedContentVisibility,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            BigDecimal qualityScore,
            Severity maxSeverity,
            boolean requiresManualReview,
            SemanticState semanticState,
            List<SemanticStageDetail> semanticStages,
            String storedReviewState,
            JsonNode persistedDisplayMetrics,
            JsonNode improvementPlan,
            String profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion,
            String sourceSha256,
            String configFingerprint,
            Instant evaluatedAt,
            List<FindingDetail> findings,
            List<RevisionSummary> revisionHistory
    ) {

        public RowDetailSnapshot {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(
                    contentArtifactRunId,
                    "contentArtifactRunId"
            );
            Objects.requireNonNull(contentArtifactId, "contentArtifactId");
            if (revisionNumber < 1 || rowNumber < 1
                    || rowVersion < 0 || reviewVersion < 0) {
                throw new IllegalArgumentException(
                        "row detail versions and numbers are invalid"
                );
            }
            Objects.requireNonNull(trigger, "trigger");
            Objects.requireNonNull(evaluationStatus, "evaluationStatus");
            Objects.requireNonNull(semanticCachePolicy, "semanticCachePolicy");
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
            providerLimits = Objects.requireNonNull(
                    providerLimits,
                    "providerLimits"
            );
            Objects.requireNonNull(sourceState, "sourceState");
            Objects.requireNonNull(
                    storedContentVisibility,
                    "storedContentVisibility"
            );
            Objects.requireNonNull(semanticState, "semanticState");
            semanticStages = List.copyOf(
                    semanticStages == null ? List.of() : semanticStages
            );
            persistedDisplayMetrics = copy(persistedDisplayMetrics);
            improvementPlan = copy(improvementPlan);
            requireHash(sourceSha256, "sourceSha256");
            requireHash(configFingerprint, "configFingerprint");
            findings = List.copyOf(findings == null ? List.of() : findings);
            revisionHistory = List.copyOf(
                    revisionHistory == null ? List.of() : revisionHistory
            );
        }

        @Override
        public String toString() {
            return "RowDetailSnapshot[runId=" + runId
                    + ", rowId=" + rowId
                    + ", rowEvaluationId=" + rowEvaluationId
                    + ", revisionNumber=" + revisionNumber
                    + ", userIdHmac=[REDACTED]"
                    + ", content=[PRIVATE_ARTIFACT]"
                    + "]";
        }
    }

    /**
     * Safe operational provenance for one bounded semantic attempt.
     *
     * <p>It deliberately excludes prompts, model responses, private artifact
     * locators and chain-of-thought.</p>
     */
    public record SemanticStageDetail(
            UUID stageAttemptId,
            String taskType,
            String itemRef,
            String evaluatorCode,
            UUID evaluatorVersionId,
            Integer evaluatorVersion,
            String evaluatorPromptVersion,
            int attemptNumber,
            String status,
            String modelFingerprint,
            String promptVersion,
            String rubricVersion,
            String outputSchemaVersion,
            UUID semanticExecutionId,
            String failureReasonCode,
            int inputTokens,
            int outputTokens,
            long latencyMillis,
            Instant startedAt,
            Instant completedAt
    ) {

        public SemanticStageDetail {
            Objects.requireNonNull(stageAttemptId, "stageAttemptId");
            taskType = bounded(taskType, "taskType", 40);
            itemRef = nullableBounded(itemRef, "itemRef", 160);
            evaluatorCode = nullableBounded(
                    evaluatorCode,
                    "evaluatorCode",
                    120
            );
            evaluatorPromptVersion = nullableBounded(
                    evaluatorPromptVersion,
                    "evaluatorPromptVersion",
                    160
            );
            boolean evaluatorMetadataPresent = evaluatorCode != null
                    || evaluatorVersionId != null
                    || evaluatorVersion != null
                    || evaluatorPromptVersion != null;
            if (evaluatorMetadataPresent
                    && (!"CONFIGURABLE_EVALUATOR_EXECUTE".equals(taskType)
                    || evaluatorCode == null
                    || evaluatorVersionId == null
                    || evaluatorVersion == null
                    || evaluatorVersion < 1
                    || evaluatorPromptVersion == null)) {
                throw new IllegalArgumentException(
                        "semantic evaluator metadata is inconsistent"
                );
            }
            if (attemptNumber < 1) {
                throw new IllegalArgumentException(
                        "semantic stage attemptNumber must be positive"
                );
            }
            status = bounded(status, "status", 32);
            requireHash(modelFingerprint, "modelFingerprint");
            promptVersion = bounded(promptVersion, "promptVersion", 160);
            rubricVersion = bounded(rubricVersion, "rubricVersion", 160);
            outputSchemaVersion = bounded(
                    outputSchemaVersion,
                    "outputSchemaVersion",
                    160
            );
            Objects.requireNonNull(
                    semanticExecutionId,
                    "semanticExecutionId"
            );
            failureReasonCode = nullableBounded(
                    failureReasonCode,
                    "failureReasonCode",
                    80
            );
            if (inputTokens < 0 || outputTokens < 0 || latencyMillis < 0) {
                throw new IllegalArgumentException(
                        "semantic stage counters cannot be negative"
                );
            }
            Objects.requireNonNull(startedAt, "startedAt");
            if (completedAt != null && completedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException(
                        "semantic stage completion precedes start"
                );
            }
        }
    }

    public record FindingDetail(
            UUID id,
            String ruleCode,
            Severity severity,
            String source,
            boolean blocksRelease,
            JsonNode evidence,
            JsonNode details,
            String rationaleCode,
            String verificationStatus,
            FindingResolution resolution,
            RemediationDetail remediation
    ) {

        public FindingDetail {
            Objects.requireNonNull(id, "id");
            ruleCode = bounded(ruleCode, "ruleCode", 100);
            Objects.requireNonNull(severity, "severity");
            source = bounded(source, "source", 24);
            evidence = copy(evidence);
            details = copy(details);
            rationaleCode = nullableBounded(
                    rationaleCode,
                    "rationaleCode",
                    100
            );
            verificationStatus = bounded(
                    verificationStatus,
                    "verificationStatus",
                    32
            );
            resolution = Objects.requireNonNull(resolution, "resolution");
            remediation = Objects.requireNonNull(remediation, "remediation");
        }
    }

    public record RemediationDetail(
            String status,
            String reasonCode,
            String actionCode,
            List<String> targetFields,
            String guidance,
            JsonNode constraints,
            boolean requiresExternalFact,
            String source,
            String validationStatus,
            String definitionVersion
    ) {

        public RemediationDetail {
            status = bounded(status, "status", 32);
            reasonCode = nullableBounded(reasonCode, "reasonCode", 80);
            actionCode = nullableBounded(actionCode, "actionCode", 80);
            targetFields = List.copyOf(
                    targetFields == null ? List.of() : targetFields
            );
            guidance = nullableBounded(guidance, "guidance", 2_000);
            constraints = copy(constraints);
            source = nullableBounded(source, "source", 32);
            validationStatus = nullableBounded(
                    validationStatus,
                    "validationStatus",
                    32
            );
            definitionVersion = nullableBounded(
                    definitionVersion,
                    "definitionVersion",
                    80
            );
            validateRemediation(
                    status,
                    reasonCode,
                    actionCode,
                    targetFields,
                    guidance,
                    constraints,
                    requiresExternalFact,
                    source,
                    validationStatus,
                    definitionVersion
            );
        }
    }

    public record RevisionSummary(
            UUID rowEvaluationId,
            int revisionNumber,
            UUID parentRowEvaluationId,
            EvaluationTrigger trigger,
            RowEvaluationStatus status,
            boolean contributesToBatchVerdict,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            long reviewVersion,
            BigDecimal qualityScore,
            CacheStatus cacheStatus,
            String createdBy,
            Instant createdAt,
            Instant completedAt
    ) {

        public RevisionSummary {
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (revisionNumber < 1 || reviewVersion < 0) {
                throw new IllegalArgumentException(
                        "revision summary versions are invalid"
                );
            }
            Objects.requireNonNull(trigger, "trigger");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(cacheStatus, "cacheStatus");
            createdBy = bounded(createdBy, "createdBy", 255);
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record ContentProjection(String title, String description) {

        public ContentProjection {
            title = Objects.requireNonNull(title, "title");
            description = Objects.requireNonNull(
                    description,
                    "description"
            );
        }

        @Override
        public String toString() {
            return "ContentProjection[REDACTED_PUSH_CONTENT]";
        }
    }

    public record CorpusDetail(
            String status,
            UUID basisRunId,
            String duplicateType,
            String clusterId,
            int clusterSize,
            boolean semanticNearDuplicate,
            boolean canonicalForBatchVerdict
    ) {

        public CorpusDetail {
            status = bounded(status, "status", 32);
            duplicateType = nullableBounded(
                    duplicateType,
                    "duplicateType",
                    32
            );
            clusterId = nullableBounded(clusterId, "clusterId", 160);
            if (clusterSize < 0) {
                throw new IllegalArgumentException(
                        "clusterSize cannot be negative"
                );
            }
            if (clusterId != null && clusterSize < 1) {
                throw new IllegalArgumentException(
                        "clusterSize must be positive when clusterId is set"
                );
            }
            if (semanticNearDuplicate
                    && (clusterId == null
                    || clusterSize < 2
                    || !"SEMANTIC".equals(duplicateType))) {
                throw new IllegalArgumentException(
                        "semantic near-duplicate metadata is inconsistent"
                );
            }
        }
    }

    public record LineageDetail(
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            String profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion,
            String sourceSha256,
            String configFingerprint,
            Instant evaluatedAt
    ) {
    }

    public record AllowedAction(
            String code,
            boolean enabled,
            String disabledReason
    ) {

        public AllowedAction {
            code = bounded(code, "code", 80);
            disabledReason = nullableBounded(
                    disabledReason,
                    "disabledReason",
                    100
            );
            if (enabled && disabledReason != null) {
                throw new IllegalArgumentException(
                        "enabled action cannot have disabledReason"
                );
            }
        }
    }

    public record RowDetail(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            int revisionNumber,
            EvaluationTrigger trigger,
            RowEvaluationStatus evaluationStatus,
            boolean contributesToBatchVerdict,
            long rowVersion,
            long reviewVersion,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            UUID semanticExecutionRef,
            int rowNumber,
            String maskedUserId,
            String contentHash,
            String platform,
            String provider,
            String providerProfileVersion,
            DetailSourceState sourceState,
            DetailContentVisibility contentVisibility,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            BigDecimal qualityScore,
            Severity maxSeverity,
            boolean requiresManualReview,
            String semanticState,
            List<SemanticStageDetail> semanticStages,
            DetailReviewState reviewState,
            ContentProjection content,
            Map<String, Object> displayMetrics,
            JsonNode dimensions,
            List<FindingDetail> findings,
            JsonNode improvementPlan,
            CorpusDetail corpus,
            LineageDetail lineage,
            List<RevisionSummary> revisionHistory,
            List<AllowedAction> allowedActions
    ) {

        public RowDetail {
            semanticStages = List.copyOf(
                    semanticStages == null ? List.of() : semanticStages
            );
            displayMetrics = Collections.unmodifiableMap(
                    new LinkedHashMap<>(
                            displayMetrics == null
                                    ? Map.of()
                                    : displayMetrics
                    )
            );
            findings = List.copyOf(findings == null ? List.of() : findings);
            revisionHistory = List.copyOf(
                    revisionHistory == null ? List.of() : revisionHistory
            );
            allowedActions = List.copyOf(
                    allowedActions == null ? List.of() : allowedActions
            );
        }

        public String etag() {
            return "\"push-row-" + rowVersion + "\"";
        }

        @Override
        public String toString() {
            return "RowDetail[runId=" + runId
                    + ", rowId=" + rowId
                    + ", rowEvaluationId=" + rowEvaluationId
                    + ", content=[REDACTED_PUSH_CONTENT]"
                    + "]";
        }
    }

    public record ReviewCommand(
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            long expectedReviewVersion,
            ReviewAction action,
            UUID findingId,
            String reason,
            String manualDraftHash,
            String actorId,
            Instant occurredAt
    ) {

        public ReviewCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (expectedReviewVersion < 0) {
                throw new IllegalArgumentException(
                        "expectedReviewVersion cannot be negative"
                );
            }
            Objects.requireNonNull(action, "action");
            boolean findingAction = action == ReviewAction.ACCEPT_FINDING
                    || action == ReviewAction.DISMISS_FINDING;
            if (findingAction != (findingId != null)) {
                throw new IllegalArgumentException(
                        "findingId must be supplied only for finding actions"
                );
            }
            reason = bounded(reason, "reason", 2_000);
            if (manualDraftHash != null
                    && !manualDraftHash.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "manualDraftHash must be lowercase SHA-256"
                );
            }
            actorId = bounded(actorId, "actorId", 255);
            Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    public record ReviewResult(
            UUID rowEvaluationId,
            ReviewAction action,
            UUID findingId,
            Verdict previousEffectiveVerdict,
            Verdict effectiveVerdict,
            DetailReviewState reviewState,
            long reviewVersion,
            Instant occurredAt
    ) {

        public ReviewResult {
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(
                    previousEffectiveVerdict,
                    "previousEffectiveVerdict"
            );
            Objects.requireNonNull(effectiveVerdict, "effectiveVerdict");
            Objects.requireNonNull(reviewState, "reviewState");
            if (reviewVersion < 1) {
                throw new IllegalArgumentException(
                        "reviewVersion must be positive"
                );
            }
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        public String etag() {
            return "\"push-review-" + reviewVersion + "\"";
        }
    }

    private static JsonNode copy(JsonNode value) {
        return value == null
                ? com.fasterxml.jackson.databind.node.JsonNodeFactory.instance
                        .objectNode()
                : value.deepCopy();
    }

    private static void validateRemediation(
            String status,
            String reasonCode,
            String actionCode,
            List<String> targetFields,
            String guidance,
            JsonNode constraints,
            boolean requiresExternalFact,
            String source,
            String validationStatus,
            String definitionVersion
    ) {
        if (!constraints.isArray()) {
            throw new IllegalArgumentException(
                    "remediation constraints must be an array"
            );
        }
        java.util.ArrayList<RemediationConstraint> parsed =
                new java.util.ArrayList<>();
        constraints.forEach(value -> parsed.add(
                RemediationConstraint.valueOf(value.asText())
        ));
        new Remediation(
                RemediationStatus.valueOf(status),
                reasonCode == null
                        ? null
                        : RemediationReason.valueOf(reasonCode),
                actionCode == null
                        ? null
                        : RemediationAction.valueOf(actionCode),
                targetFields,
                guidance,
                parsed,
                requiresExternalFact,
                RemediationSource.valueOf(source),
                RemediationValidationStatus.valueOf(validationStatus),
                definitionVersion
        );
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    name + " must be lowercase SHA-256"
            );
        }
    }

    private static String bounded(
            String value,
            String name,
            int maximum
    ) {
        String normalized = nullableBounded(value, name, maximum);
        if (normalized == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return normalized;
    }

    private static String nullableBounded(
            String value,
            String name,
            int maximum
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maximum
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }
}
