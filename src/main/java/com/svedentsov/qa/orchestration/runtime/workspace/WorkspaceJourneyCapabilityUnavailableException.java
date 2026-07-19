package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;

import java.util.Objects;

/** Fail-closed result used when no trusted typed adapter can execute a workspace capability. */
final class WorkspaceJourneyCapabilityUnavailableException extends RuntimeException
        implements AgentTaskExecutionHandler.Failure {

    private final String capabilityId;
    private final String failureCode;
    private final AgentTaskExecutionHandler.Disposition disposition;

    WorkspaceJourneyCapabilityUnavailableException(
            String capabilityId,
            String failureCode,
            AgentTaskExecutionHandler.Disposition disposition
    ) {
        super(Objects.requireNonNull(failureCode, "failureCode"));
        this.capabilityId = Objects.requireNonNull(capabilityId, "capabilityId");
        this.failureCode = failureCode;
        this.disposition = Objects.requireNonNull(disposition, "disposition");
    }

    String capabilityId() {
        return capabilityId;
    }

    @Override
    public String failureCode() {
        return failureCode;
    }

    @Override
    public AgentTaskExecutionHandler.Disposition disposition() {
        return disposition;
    }
}
