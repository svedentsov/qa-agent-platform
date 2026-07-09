package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Route Step Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceRouteStepStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    BLOCKED,
    FAILED
}
