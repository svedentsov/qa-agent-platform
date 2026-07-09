package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Перечисляет допустимые значения Post Run Review Signal для контура post-run анализа agent runtime.
 */
public enum PostRunReviewSignal {
    FAILED_TRAJECTORY,
    DENIED_BY_MODE,
    TOOL_FAILURE,
    APPROVAL_RESUME,
    MEMORY_PROPOSED,
    SKILL_UPDATE_PROPOSED,
    NEGATIVE_FEEDBACK,
    TASK_BLOCKED
}
