package com.svedentsov.qa.orchestration.runtime.command;

/**
 * Перечисляет допустимые значения Deterministic Command Execution Status для контура детерминированных команд agent runtime.
 */
public enum DeterministicCommandExecutionStatus {
    EXECUTED,
    PENDING_CONFIRMATION,
    VALIDATION_FAILED,
    UNSUPPORTED,
    FAILED
}
