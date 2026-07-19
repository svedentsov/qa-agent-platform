package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Перечисляет допустимые значения Agent Task Workspace Defect Status для контура рабочих областей agent runtime.
 */
public enum AgentTaskWorkspaceDefectStatus {
    UNKNOWN,
    READY,
    RUNNING,
    OPEN,
    FIXED,
    RETEST_READY,
    RETEST_RUNNING,
    RETEST_PASSED,
    RETEST_FAILED,
    RETEST_UNKNOWN,
    BLOCKED,
    TIMED_OUT,
    CANCELLED,
    SKIPPED,
    CLOSED
}
