package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;

import java.util.Objects;

/**
 * Decrypted in-memory task input. It must never be logged or persisted as
 * ordinary metadata.
 */
public final class PrivateSemanticBatch {

    private final PushSemanticBatchAccess access;
    private final SemanticTaskInput taskInput;

    private PrivateSemanticBatch(
            PushSemanticBatchAccess access,
            SemanticTaskInput taskInput
    ) {
        this.access = Objects.requireNonNull(access, "access");
        this.taskInput = Objects.requireNonNull(taskInput, "taskInput");
        if (taskInput.taskType() != access.taskType()
                || !PushSemanticTaskInputFingerprint.digest(taskInput)
                .equals(access.taskInputFingerprint())) {
            throw new IllegalArgumentException(
                    "private semantic task input does not match access"
            );
        }
    }

    public static PrivateSemanticBatch materialize(
            PushSemanticBatchAccess access,
            SemanticTaskInput taskInput
    ) {
        return new PrivateSemanticBatch(access, taskInput);
    }

    public PushSemanticBatchAccess access() {
        return access;
    }

    public SemanticTaskInput taskInput() {
        return taskInput;
    }

    @Override
    public String toString() {
        return "PrivateSemanticBatch[semanticBatchId="
                + access.semanticBatchId()
                + ", taskType=" + access.taskType()
                + ", taskInput=[REDACTED_PRIVATE_SEMANTIC_INPUT]]";
    }
}
