package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Evaluation Fixture, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvaluationFixture(
        String id,
        String category,
        String description,
        PostRunEvidencePackage evidence,
        PostRunEvaluationExpectation expectation
) {
}
