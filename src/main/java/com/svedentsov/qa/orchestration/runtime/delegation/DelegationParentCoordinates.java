package com.svedentsov.qa.orchestration.runtime.delegation;

import java.util.Objects;
import java.util.UUID;

public record DelegationParentCoordinates(
        UUID parentExecutionId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID parentMessageId,
        UUID parentRunId,
        UUID taskId
) {
    public DelegationParentCoordinates {
        parentExecutionId = Objects.requireNonNull(parentExecutionId, "parentExecutionId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        parentMessageId = Objects.requireNonNull(parentMessageId, "parentMessageId");
        parentRunId = Objects.requireNonNull(parentRunId, "parentRunId");
        taskId = Objects.requireNonNull(taskId, "taskId");
        if (!parentMessageId.equals(turnId)) {
            throw new IllegalArgumentException(
                    "parentMessageId must be the accepted USER turn addressed by turnId");
        }
    }
}
