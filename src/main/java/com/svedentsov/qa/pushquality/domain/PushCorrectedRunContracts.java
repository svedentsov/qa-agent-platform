package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable admission contracts for a full-batch run with one selected
 * individual content correction.
 */
public final class PushCorrectedRunContracts {

    /**
     * Admission must leave enough time for the child worker to durably
     * materialize the selected correction without extending the source
     * family's absolute retention deadline.
     */
    public static final Duration MINIMUM_RETENTION_BUDGET =
            Duration.ofMinutes(30);

    private PushCorrectedRunContracts() {
    }

    public record Request(UUID rowEvaluationId, String reason) {

        public Request {
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            reason = required(reason, "reason");
        }
    }

    public record ReplayQuery(
            UUID projectId,
            String actorId,
            UUID parentRunId,
            UUID sourceRowId,
            UUID rowEvaluationId,
            long expectedParentDecisionVersion,
            String idempotencyKeyHash,
            String requestFingerprint,
            long operationGeneration
    ) {

        public ReplayQuery(
                UUID projectId,
                String actorId,
                UUID parentRunId,
                UUID sourceRowId,
                UUID rowEvaluationId,
                long expectedParentDecisionVersion,
                String idempotencyKeyHash,
                String requestFingerprint
        ) {
            this(
                    projectId,
                    actorId,
                    parentRunId,
                    sourceRowId,
                    rowEvaluationId,
                    expectedParentDecisionVersion,
                    idempotencyKeyHash,
                    requestFingerprint,
                    0L
            );
        }

        public ReplayQuery {
            Objects.requireNonNull(projectId, "projectId");
            actorId = required(actorId, "actorId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            nonNegative(
                    expectedParentDecisionVersion,
                    "expectedParentDecisionVersion"
            );
            idempotencyKeyHash = sha256(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            requestFingerprint = sha256(
                    requestFingerprint,
                    "requestFingerprint"
            );
            generation(operationGeneration);
        }
    }

    public record AdmissionCommand(
            UUID childRunId,
            UUID parentRunId,
            UUID projectId,
            UUID sourceRowId,
            UUID rowEvaluationId,
            UUID semanticApprovalId,
            UUID correctionArtifactId,
            String actorId,
            String sourceArtifactUri,
            String sourceSha256,
            String correctionArtifactLocator,
            String correctionArtifactSha256,
            String selectedContentHash,
            Instant correctionRetentionDeadline,
            long expectedParentDecisionVersion,
            String idempotencyKeyHash,
            String requestFingerprint,
            String reasonFingerprint,
            long operationGeneration,
            Instant requestedAt
    ) {

        public AdmissionCommand(
                UUID childRunId,
                UUID parentRunId,
                UUID projectId,
                UUID sourceRowId,
                UUID rowEvaluationId,
                UUID semanticApprovalId,
                UUID correctionArtifactId,
                String actorId,
                String sourceArtifactUri,
                String sourceSha256,
                String correctionArtifactLocator,
                String correctionArtifactSha256,
                String selectedContentHash,
                Instant correctionRetentionDeadline,
                long expectedParentDecisionVersion,
                String idempotencyKeyHash,
                String requestFingerprint,
                String reasonFingerprint,
                Instant requestedAt
        ) {
            this(
                    childRunId,
                    parentRunId,
                    projectId,
                    sourceRowId,
                    rowEvaluationId,
                    semanticApprovalId,
                    correctionArtifactId,
                    actorId,
                    sourceArtifactUri,
                    sourceSha256,
                    correctionArtifactLocator,
                    correctionArtifactSha256,
                    selectedContentHash,
                    correctionRetentionDeadline,
                    expectedParentDecisionVersion,
                    idempotencyKeyHash,
                    requestFingerprint,
                    reasonFingerprint,
                    0L,
                    requestedAt
            );
        }

        public AdmissionCommand {
            Objects.requireNonNull(childRunId, "childRunId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            if (childRunId.equals(parentRunId)) {
                throw new IllegalArgumentException(
                        "corrected run must differ from its parent"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(semanticApprovalId, "semanticApprovalId");
            Objects.requireNonNull(
                    correctionArtifactId,
                    "correctionArtifactId"
            );
            actorId = required(actorId, "actorId");
            sourceArtifactUri = required(
                    sourceArtifactUri,
                    "sourceArtifactUri"
            );
            sourceSha256 = sha256(sourceSha256, "sourceSha256");
            correctionArtifactLocator = required(
                    correctionArtifactLocator,
                    "correctionArtifactLocator"
            );
            correctionArtifactSha256 = sha256(
                    correctionArtifactSha256,
                    "correctionArtifactSha256"
            );
            selectedContentHash = sha256(
                    selectedContentHash,
                    "selectedContentHash"
            );
            Objects.requireNonNull(
                    correctionRetentionDeadline,
                    "correctionRetentionDeadline"
            );
            nonNegative(
                    expectedParentDecisionVersion,
                    "expectedParentDecisionVersion"
            );
            idempotencyKeyHash = sha256(
                    idempotencyKeyHash,
                    "idempotencyKeyHash"
            );
            requestFingerprint = sha256(
                    requestFingerprint,
                    "requestFingerprint"
            );
            reasonFingerprint = sha256(
                    reasonFingerprint,
                    "reasonFingerprint"
            );
            generation(operationGeneration);
            Objects.requireNonNull(requestedAt, "requestedAt");
        }

        public ReplayQuery replayQuery() {
            return new ReplayQuery(
                    projectId,
                    actorId,
                    parentRunId,
                    sourceRowId,
                    rowEvaluationId,
                    expectedParentDecisionVersion,
                    idempotencyKeyHash,
                    requestFingerprint,
                    operationGeneration
            );
        }
    }

    private static void generation(long value) {
        if (value < 0 || value > 999_999_999L) {
            throw new IllegalArgumentException(
                    "operationGeneration must be within [0, 999999999]"
            );
        }
    }

    /**
     * Read-only source projection used before artifact preparation. The
     * deadline is the effective absolute cap across the selected revision,
     * its parent run, and the root run.
     */
    public record CorrectionSource(
            UUID contentRevisionId,
            String contentHash,
            String encryptedArtifactLocator,
            Instant retentionDeadline,
            boolean available
    ) {

        public CorrectionSource {
            Objects.requireNonNull(contentRevisionId, "contentRevisionId");
            contentHash = sha256(contentHash, "contentHash");
            encryptedArtifactLocator = required(
                    encryptedArtifactLocator,
                    "encryptedArtifactLocator"
            );
            Objects.requireNonNull(retentionDeadline, "retentionDeadline");
        }
    }

    public record CreatedRun(
            UUID runId,
            UUID parentRunId,
            UUID rootRunId,
            UUID changedOriginRowId,
            RunType runType,
            RunStatus status,
            boolean replay,
            Instant admittedAt
    ) {

        public CreatedRun {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            Objects.requireNonNull(rootRunId, "rootRunId");
            Objects.requireNonNull(changedOriginRowId, "changedOriginRowId");
            Objects.requireNonNull(admittedAt, "admittedAt");
            if (runId.equals(parentRunId)
                    || runType != RunType.ROW_CORRECTION
                    || status == RunStatus.UPLOADED) {
                throw new IllegalArgumentException(
                        "invalid corrected run projection"
                );
            }
        }
    }

    /**
     * Stable worker-overlay contract. The content hash identifies the
     * selected edited revision, while the locator addresses its immutable
     * child-owned encrypted copy. The recipient HMAC and row number belong to
     * the immutable source row in the parent run.
     */
    public record SelectedCorrection(
            UUID parentRunId,
            UUID sourceRowId,
            UUID originRowId,
            UUID rowEvaluationId,
            UUID contentRevisionId,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String encryptedArtifactLocator
    ) {

        public SelectedCorrection {
            Objects.requireNonNull(parentRunId, "parentRunId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(originRowId, "originRowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(contentRevisionId, "contentRevisionId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException(
                        "rowNumber must be positive"
                );
            }
            userIdHmac = sha256(userIdHmac, "userIdHmac");
            contentHash = sha256(contentHash, "contentHash");
            encryptedArtifactLocator = required(
                    encryptedArtifactLocator,
                    "encryptedArtifactLocator"
            );
        }
    }

    private static void nonNegative(long value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }

    private static String sha256(String value, String name) {
        String normalized = required(value, name).toLowerCase();
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    name + " must be a lowercase SHA-256"
            );
        }
        return normalized;
    }
}
