package com.svedentsov.qa.assistant.contract;

/** Canonical outcome independent from transport completion and response text. */
public enum AssistantTurnOutcome {
    SUCCEEDED(true, true), FAILED(false, true), SKIPPED(false, true), BLOCKED(false, true),
    PARTIAL(false, true), TIMED_OUT(false, true), CANCELLED(false, true),
    PENDING_APPROVAL(false, false), CONTROLLED_STOP(false, true), PROVIDER_ERROR(false, true),
    BUDGET_EXHAUSTED(false, true);

    private final boolean successful;
    private final boolean terminal;

    AssistantTurnOutcome(boolean successful, boolean terminal) {
        this.successful = successful;
        this.terminal = terminal;
    }

    public boolean successful() {
        return successful;
    }

    public boolean terminal() {
        return terminal;
    }
}
