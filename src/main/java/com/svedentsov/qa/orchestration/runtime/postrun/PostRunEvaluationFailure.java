package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Evaluation Failure, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvaluationFailure(
        String fixtureId,
        String gate,
        String message
) {
}
