package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Subject-neutral semantic runtime input. A batch approval can authorize the
 * execution while accepted findings remain bound to one immutable row
 * evaluation.
 */
public record PushSemanticEvaluationRequest(
    UUID projectId,
    UUID sourceRunId,
    UUID sourceRowId,
    UUID rowEvaluationId,
    UUID contentRevisionId,
    String contentHash,
    int profileVersion,
    String configFingerprint,
    String promptVersion,
    String rubricVersion,
    String modelCapabilityProfileVersion,
    String modelFingerprint,
    UUID approvalId,
    String campaignType,
    String locale,
    String platformProfileVersion,
    Instant retentionDeadline,
    SemanticCachePolicy semanticCachePolicy,
    EvaluationSubjectType evaluationSubjectType,
    UUID evaluationSubjectId,
    ProfileRuntimeSnapshot profileRuntime,
    String campaignContext
) {

    private static final String HASH_PATTERN = "[0-9a-f]{64}";

    public PushSemanticEvaluationRequest {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(sourceRunId, "sourceRunId");
        Objects.requireNonNull(sourceRowId, "sourceRowId");
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        Objects.requireNonNull(contentRevisionId, "contentRevisionId");
        hash(contentHash, "contentHash");
        if (profileVersion < 1) {
            throw new IllegalArgumentException(
                "profileVersion must be positive"
            );
        }
        hash(configFingerprint, "configFingerprint");
        Objects.requireNonNull(approvalId, "approvalId");
        campaignType = required(campaignType, "campaignType");
        locale = required(locale, "locale");
        platformProfileVersion = required(
            platformProfileVersion,
            "platformProfileVersion"
        );
        Objects.requireNonNull(retentionDeadline, "retentionDeadline");
        Objects.requireNonNull(semanticCachePolicy, "semanticCachePolicy");
        Objects.requireNonNull(
            evaluationSubjectType,
            "evaluationSubjectType"
        );
        Objects.requireNonNull(evaluationSubjectId, "evaluationSubjectId");
        campaignContext = boundedNullable(
            campaignContext,
            "campaignContext",
            2_000
        );
    }

    public static PushSemanticEvaluationRequest forRowRevision(
        ClaimedJob job
    ) {
        return forRowRevision(job, null);
    }

    public static PushSemanticEvaluationRequest forRowRevision(
        ClaimedJob job,
        ProfileRuntimeSnapshot profileRuntime
    ) {
        return forRowRevision(job, profileRuntime, null);
    }

    public static PushSemanticEvaluationRequest forRowRevision(
        ClaimedJob job,
        ProfileRuntimeSnapshot profileRuntime,
        String campaignContext
    ) {
        ClaimedJob required = Objects.requireNonNull(job, "job");
        return new PushSemanticEvaluationRequest(
            required.projectId(),
            required.resource().sourceRunId(),
            required.resource().sourceRowId(),
            required.resource().rowEvaluationId(),
            required.contentRevisionId(),
            required.contentHash(),
            required.profileVersion(),
            required.configFingerprint(),
            required.promptVersion(),
            required.rubricVersion(),
            required.modelCapabilityProfileVersion(),
            required.modelFingerprint(),
            required.approvalId(),
            required.campaignType(),
            required.locale(),
            required.platformProfileVersion(),
            required.retentionDeadline(),
            required.resource().semanticCachePolicy(),
            EvaluationSubjectType.ROW_REVISION,
            required.resource().rowEvaluationId(),
            profileRuntime,
            campaignContext
        );
    }

    public PushSemanticEvaluationRequest(
        UUID projectId,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID rowEvaluationId,
        UUID contentRevisionId,
        String contentHash,
        int profileVersion,
        String configFingerprint,
        String promptVersion,
        String rubricVersion,
        String modelCapabilityProfileVersion,
        String modelFingerprint,
        UUID approvalId,
        String campaignType,
        String locale,
        String platformProfileVersion,
        Instant retentionDeadline,
        SemanticCachePolicy semanticCachePolicy,
        EvaluationSubjectType evaluationSubjectType,
        UUID evaluationSubjectId,
        ProfileRuntimeSnapshot profileRuntime
    ) {
        this(
            projectId,
            sourceRunId,
            sourceRowId,
            rowEvaluationId,
            contentRevisionId,
            contentHash,
            profileVersion,
            configFingerprint,
            promptVersion,
            rubricVersion,
            modelCapabilityProfileVersion,
            modelFingerprint,
            approvalId,
            campaignType,
            locale,
            platformProfileVersion,
            retentionDeadline,
            semanticCachePolicy,
            evaluationSubjectType,
            evaluationSubjectId,
            profileRuntime,
            null
        );
    }

    public PushSemanticEvaluationRequest(
        UUID projectId,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID rowEvaluationId,
        UUID contentRevisionId,
        String contentHash,
        int profileVersion,
        String configFingerprint,
        String promptVersion,
        String rubricVersion,
        String modelCapabilityProfileVersion,
        String modelFingerprint,
        UUID approvalId,
        String campaignType,
        String locale,
        String platformProfileVersion,
        Instant retentionDeadline,
        SemanticCachePolicy semanticCachePolicy,
        EvaluationSubjectType evaluationSubjectType,
        UUID evaluationSubjectId
    ) {
        this(
            projectId,
            sourceRunId,
            sourceRowId,
            rowEvaluationId,
            contentRevisionId,
            contentHash,
            profileVersion,
            configFingerprint,
            promptVersion,
            rubricVersion,
            modelCapabilityProfileVersion,
            modelFingerprint,
            approvalId,
            campaignType,
            locale,
            platformProfileVersion,
            retentionDeadline,
            semanticCachePolicy,
            evaluationSubjectType,
            evaluationSubjectId,
            null,
            null
        );
    }

    private static void hash(String value, String name) {
        if (value == null || !value.matches(HASH_PATTERN)) {
            throw new IllegalArgumentException(
                name + " must be a lowercase SHA-256 hash"
            );
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    private static String boundedNullable(
        String value,
        String name,
        int maxLength
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.codePointCount(0, normalized.length()) > maxLength) {
            throw new IllegalArgumentException(
                name + " exceeds " + maxLength + " characters"
            );
        }
        return normalized;
    }
}
