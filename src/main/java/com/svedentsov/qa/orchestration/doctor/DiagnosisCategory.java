package com.svedentsov.qa.orchestration.doctor;

/**
 * Перечисляет допустимые значения Diagnosis Category для контура диагностики Agent Doctor.
 */
public enum DiagnosisCategory {
    RUNTIME_MODE,
    TOOLING,
    MEMORY,
    SKILL,
    PROMPT_BOUNDARY,
    POLICY_APPROVAL,
    MODEL_PROVIDER,
    EVIDENCE_GATHERING,
    WORKFLOW_DESIGN
}
