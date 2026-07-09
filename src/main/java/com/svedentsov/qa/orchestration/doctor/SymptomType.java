package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Symptom Type для контура диагностики Agent Doctor.
 */
public enum SymptomType {
    REPEATED_FAILURE,
    TOOL_LOOP,
    TOOL_ERROR,
    LOW_EVIDENCE,
    STALE_MEMORY,
    POLICY_FRICTION,
    TOKEN_OR_LATENCY_BLOAT,
    MODEL_PROVIDER_DEGRADATION
}
