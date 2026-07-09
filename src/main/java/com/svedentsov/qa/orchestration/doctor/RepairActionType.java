package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Repair Action Type для контура диагностики Agent Doctor.
 */
public enum RepairActionType {
    MARK_MEMORY_STALE,
    REVIEW_MEMORY_SCOPE,
    OPEN_SKILL_CURATOR_PROPOSAL,
    RECHECK_TOOL_SCHEMA,
    TUNE_RUNTIME_MODE,
    ADD_EVIDENCE_CHECK,
    OPEN_INVESTIGATION_TASK
}
