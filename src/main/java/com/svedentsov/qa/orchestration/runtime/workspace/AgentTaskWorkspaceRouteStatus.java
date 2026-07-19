package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Route Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceRouteStatus {
    RECOMMENDED,
    PLANNING_ONLY,
    FROZEN,
    RUNNING,
    COMPLETED,
    BLOCKED,
    FAILED
}
