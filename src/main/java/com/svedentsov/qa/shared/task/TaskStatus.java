package com.svedentsov.qa.shared.task;

public enum TaskStatus {
    RUNNING,
    PENDING_APPROVAL,
    COMPLETED,
    CONTROLLED_STOP,
    TIMEOUT,
    CANCELLED,
    FAILED,
    CANCELLATION_REQUESTED
}
