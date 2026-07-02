package com.svedentsov.qa.orchestration.runtime.control;

/**
 * Команды управляющего слоя, которые могут быть доставлены в активный цикл агентской среды.
 */
public enum AgentRuntimeControlCommandType {
    APPROVE,
    REJECT,
    CANCEL,
    INTERRUPT,
    STEER,
    STATUS,
    RESUME
}
