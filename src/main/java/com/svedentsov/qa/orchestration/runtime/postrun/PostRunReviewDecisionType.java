package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Перечисляет допустимые значения Post Run Review Decision Type для контура post-run анализа agent runtime.
 */
public enum PostRunReviewDecisionType {
    NO_OP,
    MEMORY_CANDIDATE,
    SKILL_PATCH_CANDIDATE,
    NEW_SKILL_CANDIDATE,
    MODE_POLICY_RECOMMENDATION,
    TEST_GAP,
    DOC_GAP,
    INCIDENT_PATTERN
}
