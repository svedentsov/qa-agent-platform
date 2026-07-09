package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Перечисляет допустимые значения Agent Learning Candidate Type для контура обучения agent runtime.
 */
public enum AgentLearningCandidateType {
    MEMORY_ENTRY,
    SKILL_PATCH,
    PROMPT_PATCH,
    TEST_MATRIX_UPDATE,
    MODE_POLICY_TUNING
}

