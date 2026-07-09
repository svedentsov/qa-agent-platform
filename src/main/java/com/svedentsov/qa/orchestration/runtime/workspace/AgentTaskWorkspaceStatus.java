package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceStatus {
    REQUESTED,
    PREPARING,
    READY,
    RUNNING,
    CHECKING,
    DEFECT_FOUND,
    READY_FOR_REVIEW,
    MERGE_BLOCKED,
    MERGING,
    MERGED,
    ABANDONED,
    CLEANED,
    FAILED
}
