package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;

public enum AgentRuntimeNativeRunStatus {
    RUNNING(false),
    RESUME_PENDING(false),
    PENDING_APPROVAL(false),
    COMPLETED(true),
    CONTROLLED_STOP(true),
    PROVIDER_ERROR(true),
    BUDGET_EXHAUSTED(true),
    TIMEOUT(true),
    CANCELLED(true),
    INCOMPLETE(true),
    FAILED(true),
    RECOVERY_ACTION_REQUIRED(true);

    private final boolean terminal;

    AgentRuntimeNativeRunStatus(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean terminal() {
        return terminal;
    }

    public static AgentRuntimeNativeRunStatus fromRuntime(AgentRuntimeStatus status) {
        AgentRuntimeStatus value = status == null ? AgentRuntimeStatus.FAILED : status;
        return valueOf(value.name());
    }
}
