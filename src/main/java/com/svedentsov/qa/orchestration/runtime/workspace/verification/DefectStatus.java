package com.svedentsov.qa.orchestration.runtime.workspace.verification;

/** Состояния дефекта, включая отдельный жизненный цикл ретеста. */
public enum DefectStatus {
    UNKNOWN,
    READY,
    RUNNING,
    OPEN,
    FIXED,
    RETEST_READY,
    RETEST_RUNNING,
    RETEST_PASSED,
    RETEST_FAILED,
    RETEST_UNKNOWN,
    BLOCKED,
    TIMED_OUT,
    CANCELLED,
    SKIPPED,
    CLOSED;

    public boolean terminal() {
        return switch (this) {
            case BLOCKED, TIMED_OUT, CANCELLED, SKIPPED, CLOSED -> true;
            case UNKNOWN, READY, RUNNING, OPEN, FIXED, RETEST_READY, RETEST_RUNNING,
                 RETEST_PASSED, RETEST_FAILED, RETEST_UNKNOWN -> false;
        };
    }
}
