package com.svedentsov.qa.orchestration.runtime.command;

/**
 * Перечисляет допустимые значения Deterministic Command Intent для контура детерминированных команд agent runtime.
 */
public enum DeterministicCommandIntent {
    LIST,
    CREATE,
    UPDATE_FIELD,
    UPDATE_STATUS,
    CLONE,
    DELETE,
    ARCHIVE,
    RESTORE,
    ENABLE,
    DISABLE,
    RUN,
    SYNC,
    APPROVE,
    REJECT,
    PUBLISH,
    MOVE,
    BULK_UPDATE
}
