package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Полный набор состояний проверки, находки и повторного прогона. */
public enum VerificationStatus {
    UNKNOWN,
    READY,
    RUNNING,
    PASSED,
    FAILED,
    BLOCKED,
    TIMED_OUT,
    CANCELLED,
    SKIPPED;

    public boolean terminal() {
        return switch (this) {
            case PASSED, FAILED, BLOCKED, TIMED_OUT, CANCELLED, SKIPPED -> true;
            case UNKNOWN, READY, RUNNING -> false;
        };
    }
}
