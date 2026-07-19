package com.svedentsov.qa.orchestration.runtime.state;

/** Pure lifecycle phase; terminality is structural and independent from transport completion. */
public enum RuntimePhase {
    CREATED(false), PLANNING(false), EXECUTING(false), AWAITING_APPROVAL(false),
    COMPLETED(true), CONTROLLED_STOP(true), PROVIDER_ERROR(true), BUDGET_EXHAUSTED(true),
    TIMED_OUT(true), CANCELLED(true), INCOMPLETE(true), FAILED(true);

    private final boolean terminal;

    RuntimePhase(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean terminal() {
        return terminal;
    }
}
