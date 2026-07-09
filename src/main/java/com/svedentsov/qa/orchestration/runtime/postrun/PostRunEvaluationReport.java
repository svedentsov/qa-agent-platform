package com.svedentsov.qa.orchestration.runtime.postrun;

import java.time.Instant;
import java.util.List;

/**
 * Хранит компактный набор данных Post Run Evaluation Report, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunEvaluationReport(
        String runId,
        String reviewerVersion,
        String model,
        Instant generatedAt,
        int fixtureCount,
        boolean shadowMode,
        boolean passed,
        PostRunEvaluationMetrics metrics,
        List<PostRunEvaluationFailure> failures
) {
    public PostRunEvaluationReport {
        failures = failures == null ? List.of() : List.copyOf(failures);
    }
}
