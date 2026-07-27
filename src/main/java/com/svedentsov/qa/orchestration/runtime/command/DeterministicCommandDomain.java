package com.svedentsov.qa.orchestration.runtime.command;

/**
 * Перечисляет допустимые значения Deterministic Command Domain для контура детерминированных команд agent runtime.
 */
public enum DeterministicCommandDomain {
    TMS,
    ISSUES,
    SCHEDULE,
    INTEGRATION,
    AGENT_TASK_BOARD,
    KNOWLEDGE_BASE,
    SETTINGS
}
