package com.svedentsov.qa.orchestration.runtime.taskboard;

/**
 * Durable-статусы задачи, которые управляют очередью, retry и re-entry.
 */
public enum AgentTaskStatus {
    QUEUED,
    CLAIMED,
    RUNNING,
    WAITING_APPROVAL,
    SUCCEEDED,
    FAILED,
    BLOCKED,
    CANCELLED,
    TIMED_OUT,
    SKIPPED
}
