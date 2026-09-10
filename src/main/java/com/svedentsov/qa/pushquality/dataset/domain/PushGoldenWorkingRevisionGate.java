package com.svedentsov.qa.pushquality.dataset.domain;

import java.time.Instant;
import java.util.UUID;

/** Public metadata and payload-free readiness evidence for one immutable working revision. */
public final class PushGoldenWorkingRevisionGate {
    private PushGoldenWorkingRevisionGate() { }

    public enum State {
        EVALUATING,
        READINESS_PASSED,
        READINESS_FAILED
    }

    public record Summary(
        int requiredItems,
        int immutableItems,
        int labeledItems,
        int exactOracleItems,
        int distinctInputs,
        int evaluatedItems,
        int exactDecisionMatches
    ) { }

    public enum SuccessorState {
        CONTROL_PENDING,
        CONTROL_PREPARING,
        CONTROL_RUNNING,
        CONTROL_PASSED,
        CONTROL_FAILED,
        RELEASED,
        FAILED
    }

    /** Payload-free state of the versioned candidate created by a readiness pass. */
    public record Successor(
        UUID id,
        String candidateHash,
        SuccessorState state,
        UUID controlDatasetId,
        UUID controlRevisionId,
        UUID controlRunId,
        String isolationEvidenceHash,
        String decision,
        String failureCode,
        UUID releasedRevisionId,
        String releasedContentSha256,
        String releaseHash,
        long revision,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt
    ) { }

    public record View(
        UUID id,
        UUID projectId,
        UUID programId,
        UUID goldenDatasetId,
        UUID datasetRevisionId,
        long datasetRevision,
        String datasetContentSha256,
        String evaluatorCode,
        UUID evaluatorVersionId,
        UUID profilePublicationId,
        UUID testRunId,
        State state,
        String failureCode,
        Summary readiness,
        long revision,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        Successor successor
    ) { }
}
