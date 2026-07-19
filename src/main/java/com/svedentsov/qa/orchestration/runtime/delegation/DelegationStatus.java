package com.svedentsov.qa.orchestration.runtime.delegation;

public enum DelegationStatus {
    READY(false),
    WAITING_CHILDREN(false),
    RUNNING(false),
    RETRY_WAIT(false),
    REENTRY_PENDING(false),
    SUCCEEDED(true),
    FAILED(true),
    CANCELLED(true),
    REJECTED(true),
    OPERATOR_ACTION(true);

    private final boolean terminal;

    DelegationStatus(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean terminal() {
        return terminal;
    }
}
