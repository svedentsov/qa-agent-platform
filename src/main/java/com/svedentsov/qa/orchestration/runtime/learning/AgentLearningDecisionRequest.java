package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Хранит компактный набор данных Agent Learning Decision Request, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningDecisionRequest(
        String actor,
        String reason
) {
}
