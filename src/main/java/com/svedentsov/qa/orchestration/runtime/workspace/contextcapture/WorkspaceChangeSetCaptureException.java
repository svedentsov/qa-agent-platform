package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;

/** Stable error exposed by the deterministic capture worker without raw Git details. */
public final class WorkspaceChangeSetCaptureException extends RuntimeException
        implements AgentTaskExecutionHandler.Failure {

    private final String failureCode;

    public WorkspaceChangeSetCaptureException(String failureCode) {
        this(failureCode, null);
    }

    public WorkspaceChangeSetCaptureException(String failureCode, Throwable cause) {
        super(failureCode, cause);
        if (failureCode == null || !failureCode.matches("[A-Z0-9][A-Z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("failureCode is invalid");
        }
        this.failureCode = failureCode;
    }

    @Override
    public String failureCode() {
        return failureCode;
    }

    @Override
    public AgentTaskExecutionHandler.Disposition disposition() {
        return AgentTaskExecutionHandler.Disposition.FAILED;
    }
}
