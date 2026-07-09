package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Health Signal Type для контура диагностики Agent Doctor.
 */
public enum HealthSignalType {
    TASK_FAILURE,
    TOOL_FAILURE,
    TOOL_LOOP,
    POLICY_VIOLATION,
    APPROVAL_FRICTION,
    LATENCY_SPIKE,
    TOKEN_BLOAT,
    LOW_EVIDENCE,
    MEMORY_STALE,
    SKILL_REGRESSION,
    CAPABILITY_MISMATCH,
    MODEL_PROVIDER_ERROR
}
