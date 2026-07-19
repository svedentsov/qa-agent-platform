package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Перечисляет допустимые значения Post Run Review Status для контура post-run анализа agent runtime.
 */
public enum PostRunReviewStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    SKIPPED,
    FAILED_RETRYABLE,
    FAILED_FINAL,
    CANCELLED,
    RECOVERY_ACTION_REQUIRED
}
