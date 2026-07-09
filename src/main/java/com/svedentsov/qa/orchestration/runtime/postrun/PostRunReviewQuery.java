package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Хранит компактный набор данных Post Run Review Query, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewQuery(
        String status,
        String outcome,
        String source,
        String runtimeModeId,
        int limit
) {
    public PostRunReviewQuery {
        limit = Math.max(1, Math.min(limit <= 0 ? 100 : limit, 200));
    }
}
