package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Состояние кандидата до превращения в review proposal.
 */
public enum CandidateStatus {
    EXTRACTED,
    DRAFT,
    BLOCKED_BY_SAFETY,
    PROMOTED,
    SUPERSEDED
}
