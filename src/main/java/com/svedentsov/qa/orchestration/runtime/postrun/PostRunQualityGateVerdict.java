package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Перечисляет допустимые значения Post Run Quality Gate Verdict для контура post-run анализа agent runtime.
 */
public enum PostRunQualityGateVerdict {
    ALLOW_CANDIDATE_CREATION,
    NOT_EVALUATED,
    NO_OP_LOW_VALUE,
    BLOCK_BY_SAFETY
}
