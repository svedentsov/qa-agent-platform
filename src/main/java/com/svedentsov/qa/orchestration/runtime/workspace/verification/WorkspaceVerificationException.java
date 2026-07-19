package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Ошибка закрытой проверки команды или перехода. */
public final class WorkspaceVerificationException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    private final String reasonCode;

    public WorkspaceVerificationException(String reasonCode, String message) {
        this(reasonCode, message, null);
    }

    public WorkspaceVerificationException(String reasonCode, String message, Throwable cause) {
        super(message, cause);
        this.reasonCode = reasonCode == null ? "WORKSPACE_VERIFICATION_FAILED" : reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
