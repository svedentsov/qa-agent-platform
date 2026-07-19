package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Check Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceCheckStatus {
    UNKNOWN,
    READY,
    PENDING,
    RUNNING,
    PASSED,
    FAILED,
    BLOCKED,
    TIMED_OUT,
    CANCELLED,
    SKIPPED
}
