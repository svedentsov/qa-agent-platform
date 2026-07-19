package com.svedentsov.qa.orchestration.runtime.delegation;

record DelegationReconciliationResult(
        long cancelled,
        long operatorAction
) {
    public DelegationReconciliationResult {
        if (cancelled < 0 || operatorAction < 0) {
            throw new IllegalArgumentException("reconciliation counts must not be negative");
        }
    }

    public long total() {
        return cancelled + operatorAction;
    }
}
