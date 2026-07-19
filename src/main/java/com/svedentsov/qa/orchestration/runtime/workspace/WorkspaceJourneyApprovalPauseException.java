package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;

import java.util.Objects;
import java.util.UUID;

/** Typed signal that must become a durable non-terminal WAITING_APPROVAL task. */
final class WorkspaceJourneyApprovalPauseException extends RuntimeException
        implements AgentTaskExecutionHandler.Failure {

    private final String flowId;
    private final UUID pauseId;
    private final String failureCode;
    private final AgentTaskExecutionHandler.Disposition disposition;

    WorkspaceJourneyApprovalPauseException(
            String flowId,
            UUID pauseId,
            String failureCode,
            AgentTaskExecutionHandler.Disposition disposition
    ) {
        super(Objects.requireNonNull(failureCode, "failureCode"));
        this.flowId = WorkspaceJourneyApprovalPauseCoordinator.requireFlowId(flowId);
        this.pauseId = Objects.requireNonNull(pauseId, "pauseId");
        this.failureCode = failureCode;
        this.disposition = Objects.requireNonNull(disposition, "disposition");
        if (disposition == AgentTaskExecutionHandler.Disposition.FAILED) {
            throw new IllegalArgumentException("Approval pause cannot have FAILED disposition");
        }
    }

    String flowId() {
        return flowId;
    }

    UUID pauseId() {
        return pauseId;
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
