package com.svedentsov.qa.orchestration.runtime.workspace.execution;

public enum WorkspaceExecutionFailureCode {
    INVALID_COMMAND,
    BOARD_UNAVAILABLE,
    SCOPE_MISMATCH,
    ROUTE_REJECTED,
    PROFILE_MISMATCH,
    RECEIPT_VERIFIER_UNAVAILABLE,
    RECEIPT_REJECTED,
    STALE_LEASE,
    IDEMPOTENCY_CONFLICT,
    DISPATCHER_UNAVAILABLE,
    REPOSITORY_UNAVAILABLE
}
