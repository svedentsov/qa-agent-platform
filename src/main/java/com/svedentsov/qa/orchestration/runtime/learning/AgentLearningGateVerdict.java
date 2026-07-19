package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Перечисляет допустимые значения Agent Learning Gate Verdict для контура обучения agent runtime.
 */
public enum AgentLearningGateVerdict {
    PASSED,
    FAILED,
    NEEDS_REVIEW,
    BLOCKED,
    NOT_EVALUATED
}
