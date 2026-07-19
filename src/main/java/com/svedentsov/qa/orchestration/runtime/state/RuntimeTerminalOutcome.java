package com.svedentsov.qa.orchestration.runtime.state;

/** Terminal outcomes understood by the pure runtime kernel. */
public enum RuntimeTerminalOutcome {
    SUCCEEDED(RuntimePhase.COMPLETED),
    CONTROLLED_STOP(RuntimePhase.CONTROLLED_STOP),
    PROVIDER_ERROR(RuntimePhase.PROVIDER_ERROR),
    BUDGET_EXHAUSTED(RuntimePhase.BUDGET_EXHAUSTED),
    TIMED_OUT(RuntimePhase.TIMED_OUT),
    CANCELLED(RuntimePhase.CANCELLED),
    INCOMPLETE(RuntimePhase.INCOMPLETE),
    FAILED(RuntimePhase.FAILED);

    private final RuntimePhase phase;

    RuntimeTerminalOutcome(RuntimePhase phase) {
        this.phase = phase;
    }

    public RuntimePhase phase() {
        return phase;
    }
}
