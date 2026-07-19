package com.svedentsov.qa.orchestration.runtime.delegation;

public final class DelegationIdempotencyConflictException extends IllegalStateException {

    public DelegationIdempotencyConflictException(String delegationKey) {
        super("Delegation key is already bound to a different request: " + delegationKey);
    }
}
