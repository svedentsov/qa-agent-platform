package com.svedentsov.qa.orchestration.runtime.delegation;

public enum DelegationCancellationOutcome {
    REQUESTED,
    ALREADY_REQUESTED,
    NOT_CANCELLABLE,
    NOT_FOUND,
    STALE
}
