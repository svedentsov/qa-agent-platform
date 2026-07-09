package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Defect Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceDefectStatus {
    OPEN,
    FIXED,
    RETEST_PASSED,
    RETEST_FAILED,
    CLOSED
}
