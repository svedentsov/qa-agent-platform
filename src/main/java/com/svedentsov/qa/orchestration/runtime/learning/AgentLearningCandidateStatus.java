package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Перечисляет допустимые значения Agent Learning Candidate Status для контура обучения agent runtime.
 */
public enum AgentLearningCandidateStatus {
    DRAFT,
    PENDING_EVALUATION,
    EVALUATING,
    EVALUATED,
    CANARY,
    PROMOTED,
    REJECTED,
    ROLLED_BACK,
    BLOCKED
}

