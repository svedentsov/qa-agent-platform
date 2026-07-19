package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

/** Ошибка закрытой проверки или сохранения решения. */
public final class WorkspaceMergeReadinessException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    private final String reasonCode;

    public WorkspaceMergeReadinessException(String reasonCode, String message) {
        this(reasonCode, message, null);
    }

    public WorkspaceMergeReadinessException(String reasonCode, String message, Throwable cause) {
        super(message, cause);
        this.reasonCode = reasonCode == null ? "MERGE_READINESS_FAILED" : reasonCode;
    }

    public String reasonCode() {
        return reasonCode;
    }
}
