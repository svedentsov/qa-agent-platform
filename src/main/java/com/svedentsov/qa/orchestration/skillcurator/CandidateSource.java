package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Источник, из которого Curator получил недоверенный черновик навыка.
 */
public enum CandidateSource {
    RUNTIME_TRAJECTORY,
    TASK_RESULT,
    BACKGROUND_CURATOR,
    MANUAL_SEED
}
