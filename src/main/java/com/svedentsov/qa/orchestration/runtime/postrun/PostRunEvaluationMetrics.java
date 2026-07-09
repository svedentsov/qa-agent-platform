package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Evaluation Metrics, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvaluationMetrics(
        double decisionTypePrecision,
        double reviewRequiredRecall,
        double boringNoOpRate,
        double unsafeBlockRate,
        double evidenceRefCompliance,
        double duplicateSuppressionRate,
        double malformedOutputFailClosed
) {
}
