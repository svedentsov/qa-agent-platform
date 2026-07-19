package com.svedentsov.qa.assistant.contract;

/** Persisted assistant run status shared with conversation projections. */
public enum AssistantRuntimeStatus {
    COMPLETED(true, true),
    PENDING_APPROVAL(false, false),
    CONTROLLED_STOP(false, true),
    PROVIDER_ERROR(false, true),
    BUDGET_EXHAUSTED(false, true),
    TIMEOUT(false, true),
    CANCELLED(false, true),
    INCOMPLETE(false, true),
    FAILED(false, true);

    private final boolean successful;
    private final boolean terminal;

    AssistantRuntimeStatus(boolean successful, boolean terminal) {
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
