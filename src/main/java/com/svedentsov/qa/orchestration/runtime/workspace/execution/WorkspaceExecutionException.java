package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import java.util.Objects;

public final class WorkspaceExecutionException extends RuntimeException {
    private final WorkspaceExecutionFailureCode code;

    public WorkspaceExecutionException(WorkspaceExecutionFailureCode code, String message) {
        this(code, message, null);
    }

    public WorkspaceExecutionException(
            WorkspaceExecutionFailureCode code,
            String message,
            Throwable cause
    ) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    public WorkspaceExecutionFailureCode code() {
        return code;
    }
}
