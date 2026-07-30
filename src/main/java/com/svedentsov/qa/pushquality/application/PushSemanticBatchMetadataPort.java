package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable metadata boundary for private semantic inputs and typed stage
 * results. Source-derived payloads remain in the encrypted artifact store.
 */
public interface PushSemanticBatchMetadataPort {

    Mono<BatchMetadataWriteResult> putBatchIfAbsent(
            PersistedSemanticBatch batch
    );

    Mono<PersistedSemanticBatch> findBatch(
            UUID projectId,
            UUID semanticBatchId
    );

    Mono<StageMetadataWriteResult> putStageResultIfAbsent(
            PersistedSemanticStageResult result
    );

    Mono<PersistedSemanticStageResult> findStageResult(
            UUID projectId,
            UUID stageResultId
    );

    record PersistedSemanticBatch(
            UUID projectId,
            UUID runId,
            EvaluationSubjectType evaluationSubjectType,
            UUID evaluationSubjectId,
            UUID semanticBatchId,
            UUID artifactId,
            SemanticTaskType taskType,
            String configFingerprint,
            String taskInputFingerprint,
            String batchFingerprint,
            PushSemanticBatchVersions versions,
            List<ExpectedReference> expectedReferences,
            StoredSemanticArtifact artifact,
            SemanticBatchStatus status,
            Instant retentionDeadline,
            Instant createdAt
    ) {

        public PersistedSemanticBatch {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(
                    evaluationSubjectType,
                    "evaluationSubjectType"
            );
            Objects.requireNonNull(
                    evaluationSubjectId,
                    "evaluationSubjectId"
            );
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(taskType, "taskType");
            configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
            );
            taskInputFingerprint = hash(
                    taskInputFingerprint,
                    "taskInputFingerprint"
            );
            batchFingerprint = hash(
                    batchFingerprint,
                    "batchFingerprint"
            );
            Objects.requireNonNull(versions, "versions");
            expectedReferences = List.copyOf(expectedReferences);
            if (expectedReferences.isEmpty()
                    || expectedReferences.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "expectedReferences are required"
                );
            }
            Objects.requireNonNull(artifact, "artifact");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(retentionDeadline, "retentionDeadline");
            Objects.requireNonNull(createdAt, "createdAt");
            if (!createdAt.isBefore(retentionDeadline)) {
                throw new IllegalArgumentException(
                        "semantic batch retention must be in the future"
                );
            }
        }
    }

    record PersistedSemanticStageResult(
            UUID projectId,
            UUID runId,
            UUID semanticBatchId,
            UUID stageResultId,
            UUID semanticExecutionId,
            UUID stageAttemptId,
            SemanticTaskType taskType,
            String configFingerprint,
            String outputSchemaVersion,
            String outputFingerprint,
            int resultCount,
            UUID artifactId,
            StoredSemanticArtifact artifact,
            Instant createdAt
    ) {

        public PersistedSemanticStageResult {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(semanticBatchId, "semanticBatchId");
            Objects.requireNonNull(stageResultId, "stageResultId");
            Objects.requireNonNull(
                    semanticExecutionId,
                    "semanticExecutionId"
            );
            Objects.requireNonNull(stageAttemptId, "stageAttemptId");
            Objects.requireNonNull(taskType, "taskType");
            configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
            );
            outputSchemaVersion = version(
                    outputSchemaVersion,
                    "outputSchemaVersion"
            );
            outputFingerprint = hash(
                    outputFingerprint,
                    "outputFingerprint"
            );
            if (resultCount < 1 || resultCount > 8) {
                throw new IllegalArgumentException(
                        "semantic stage result count is invalid"
                );
            }
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(artifact, "artifact");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record BatchMetadataWriteResult(
            UUID semanticBatchId,
            String batchFingerprint,
            boolean replay
    ) {
    }

    record StageMetadataWriteResult(
            UUID stageResultId,
            String outputFingerprint,
            boolean replay
    ) {
    }

    enum SemanticBatchStatus {
        READY,
        CONSUMED,
        EXPIRED
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version"
            );
        }
        return value;
    }
}
