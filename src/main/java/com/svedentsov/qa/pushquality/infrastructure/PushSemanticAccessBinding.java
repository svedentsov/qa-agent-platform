package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .SemanticBatchStatus;

import java.time.Instant;

/**
 * Shared fail-closed comparison between an opaque capability and its durable
 * server-owned metadata.
 */
final class PushSemanticAccessBinding {

    private PushSemanticAccessBinding() {
    }

    static void requireExact(
            PushSemanticBatchAccess access,
            PersistedSemanticBatch batch,
            Instant now
    ) {
        if (batch.status() != SemanticBatchStatus.READY
                || !now.isBefore(batch.retentionDeadline())
                || !batch.projectId().equals(access.projectId())
                || !batch.runId().equals(access.runId())
                || !batch.evaluationSubjectType().equals(
                access.evaluationSubjectType()
        )
                || !batch.evaluationSubjectId().equals(
                access.evaluationSubjectId()
        )
                || !batch.semanticBatchId().equals(
                access.semanticBatchId()
        )
                || !batch.artifactId().equals(access.artifactId())
                || batch.taskType() != access.taskType()
                || !batch.configFingerprint().equals(
                access.configFingerprint()
        )
                || !batch.taskInputFingerprint().equals(
                access.taskInputFingerprint()
        )
                || !batch.batchFingerprint().equals(
                access.batchFingerprint()
        )
                || !batch.versions().equals(access.versions())
                || !batch.expectedReferences().equals(
                access.expectedReferences()
        )
                || !batch.retentionDeadline().equals(
                access.retentionDeadline()
        )) {
            throw new IllegalArgumentException(
                    "semantic batch access binding mismatch"
            );
        }
    }
}
