package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Opaque capability created only after exact task/reference coverage checks.
 */
public final class ValidatedSemanticStageResultWrite {

    public static final String CONTRACT_VALIDATION_VERSION =
            "push-semantic-stage-contract-validation-v1";

    private final UUID stageResultId;
    private final PushSemanticBatchAccess access;
    private final UUID semanticExecutionId;
    private final UUID stageAttemptId;
    private final PushSemanticTaskOutput output;
    private final String outputFingerprint;
    private final int resultCount;
    private final Instant createdAt;

    ValidatedSemanticStageResultWrite(
            UUID stageResultId,
            PushSemanticBatchAccess access,
            UUID semanticExecutionId,
            UUID stageAttemptId,
            PushSemanticTaskOutput output,
            String outputFingerprint,
            int resultCount,
            Instant createdAt
    ) {
        this.stageResultId = Objects.requireNonNull(
                stageResultId,
                "stageResultId"
        );
        this.access = Objects.requireNonNull(access, "access");
        this.semanticExecutionId = Objects.requireNonNull(
                semanticExecutionId,
                "semanticExecutionId"
        );
        this.stageAttemptId = Objects.requireNonNull(
                stageAttemptId,
                "stageAttemptId"
        );
        this.output = Objects.requireNonNull(output, "output");
        this.outputFingerprint = hash(
                outputFingerprint,
                "outputFingerprint"
        );
        if (output.taskType() != access.taskType()
                || !output.schemaVersion().equals(
                access.versions().outputSchemaVersion()
        )
                || !PushSemanticOutputFingerprint.digest(output)
                .equals(outputFingerprint)
                || resultCount < 1
                || resultCount > access.expectedReferences().size()) {
            throw new IllegalArgumentException(
                    "validated stage-result binding is inconsistent"
            );
        }
        this.resultCount = resultCount;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        if (!createdAt.isBefore(access.retentionDeadline())) {
            throw new IllegalArgumentException(
                    "stage result cannot outlive its source"
            );
        }
    }

    public UUID stageResultId() {
        return stageResultId;
    }

    public PushSemanticBatchAccess access() {
        return access;
    }

    public UUID semanticExecutionId() {
        return semanticExecutionId;
    }

    public UUID stageAttemptId() {
        return stageAttemptId;
    }

    public PushSemanticTaskOutput output() {
        return output;
    }

    public String outputFingerprint() {
        return outputFingerprint;
    }

    public int resultCount() {
        return resultCount;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "ValidatedSemanticStageResultWrite[stageResultId="
                + stageResultId
                + ", semanticBatchId=" + access.semanticBatchId()
                + ", taskType=" + access.taskType()
                + ", output=[REDACTED_TYPED_RESULT]]";
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }
}
