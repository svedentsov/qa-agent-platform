package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Жизненный цикл предложения изменения навыка.
 */
public enum ProposalStatus {
    DRAFT,
    READY_FOR_REVIEW,
    CHANGES_REQUESTED,
    APPROVED,
    APPLIED,
    REJECTED,
    SUPERSEDED
}
