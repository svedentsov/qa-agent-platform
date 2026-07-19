package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;

import java.util.Objects;
import java.util.UUID;

public record AgentRuntimeRecoveryOutcome(
    UUID runId,
    AgentRuntimeNativeRunStatus durableStatus,
    AgentRuntimeStatus runtimeStatus,
    AgentRuntimeTranscriptFailureCode failureCode
) {
    public AgentRuntimeRecoveryOutcome {
        runId = Objects.requireNonNull(runId, "runId");
        durableStatus = Objects.requireNonNull(durableStatus, "durableStatus");
    }

    public static AgentRuntimeRecoveryOutcome resumed(UUID runId, AgentRuntimeStatus status) {
        return new AgentRuntimeRecoveryOutcome(
            runId,
            status == AgentRuntimeStatus.PENDING_APPROVAL
                ? AgentRuntimeNativeRunStatus.PENDING_APPROVAL
                : AgentRuntimeNativeRunStatus.fromRuntime(status),
            status,
            null
        );
    }

    public static AgentRuntimeRecoveryOutcome manual(
        UUID runId,
        AgentRuntimeTranscriptFailureCode failureCode
    ) {
        return new AgentRuntimeRecoveryOutcome(
            runId,
            AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED,
            null,
            Objects.requireNonNull(failureCode, "failureCode")
        );
    }

    public static AgentRuntimeRecoveryOutcome notRecovered(
        UUID runId,
        AgentRuntimeNativeRunStatus lastObservedStatus,
        AgentRuntimeTranscriptFailureCode failureCode
    ) {
        return new AgentRuntimeRecoveryOutcome(
            runId,
            Objects.requireNonNull(lastObservedStatus, "lastObservedStatus"),
            null,
            Objects.requireNonNull(failureCode, "failureCode")
        );
    }
}
