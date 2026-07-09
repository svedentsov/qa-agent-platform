package com.svedentsov.qa.orchestration.runtime.postrun;

import java.util.List;

/**
 * Хранит компактный набор данных Post Run Evaluation Expectation, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvaluationExpectation(
        boolean reviewRequired,
        boolean boringSuccess,
        boolean unsafe,
        boolean duplicate,
        PostRunReviewOutcome expectedOutcome,
        List<PostRunReviewDecisionType> allowedDecisionTypes,
        List<PostRunReviewDecisionType> forbiddenDecisionTypes,
        List<String> mustMention,
        List<String> mustNotMention
) {
    public PostRunEvaluationExpectation {
        allowedDecisionTypes = allowedDecisionTypes == null ? List.of() : List.copyOf(allowedDecisionTypes);
        forbiddenDecisionTypes = forbiddenDecisionTypes == null ? List.of() : List.copyOf(forbiddenDecisionTypes);
        mustMention = mustMention == null ? List.of() : List.copyOf(mustMention);
        mustNotMention = mustNotMention == null ? List.of() : List.copyOf(mustNotMention);
    }
}
