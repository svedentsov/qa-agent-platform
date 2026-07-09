package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Route Role для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceRouteRole {
    ORCHESTRATOR,
    WORKER,
    REVIEWER,
    GATE
}
