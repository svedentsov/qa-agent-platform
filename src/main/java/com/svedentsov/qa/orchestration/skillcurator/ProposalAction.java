package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Тип изменения, которое предложение может внести в библиотеку навыков.
 */
public enum ProposalAction {
    CREATE,
    UPDATE,
    MERGE,
    DEPRECATE,
    REJECT
}
