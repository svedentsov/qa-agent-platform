package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Check Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceCheckStatus {
    PENDING,
    RUNNING,
    PASSED,
    FAILED,
    SKIPPED
}
