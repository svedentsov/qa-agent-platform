package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Хранит компактный набор данных Agent Learning Evaluation Request, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningEvaluationRequest(
        Integer limit,
        Double minimumScoreDelta,
        Integer minimumEvidenceTrajectories,
        Boolean blockOnSafetyFailure
) {
}

