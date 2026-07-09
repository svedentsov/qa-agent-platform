package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Перечисляет допустимые значения Post Run Review Outcome для контура post-run анализа agent runtime.
 */
public enum PostRunReviewOutcome {
    NO_OP,
    CANDIDATES_CREATED,
    BLOCKED_BY_SAFETY,
    SKIPPED_BY_POLICY,
    FAILED
}
