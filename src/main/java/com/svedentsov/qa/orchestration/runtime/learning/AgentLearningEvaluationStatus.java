package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Перечисляет допустимые значения Agent Learning Evaluation Status для контура обучения agent runtime.
 */
public enum AgentLearningEvaluationStatus {
    QUEUED,
    RUNNING,
    PASSED,
    NEEDS_REVIEW,
    FAILED,
    BLOCKED,
    ERROR
}

