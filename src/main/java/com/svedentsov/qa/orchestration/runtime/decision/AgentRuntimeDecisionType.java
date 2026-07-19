package com.svedentsov.qa.orchestration.runtime.decision;

/**
 * Набор действий, которые планировщик может вернуть в цикл агентской среды.
 *
 * <p>Enum является частью внутреннего контракта между планировщиком,
 * исполнителем возможности и UI-трассой. Новые значения нужно добавлять вместе с
 * покрытием исполнителя/валидатора и понятным отказом для неподдержанных профилей.</p>
 */
public enum AgentRuntimeDecisionType {
    FINAL_ANSWER,
    CAPABILITY_SEARCH,
    CAPABILITY_DESCRIBE,
    SESSION_SEARCH,
    SKILL_VIEW,
    MEMORY_PROPOSE,
    SKILL_UPDATE_PROPOSE,
    CALL_AGENT,
    DELEGATE_TASK,
    CALL_PIPELINE,
    DETERMINISTIC_COMMAND,
    SOURCE_LIST,
    SOURCE_RESOLVE,
    SOURCE_READ,
    SOURCE_SEARCH,
    CALL_RAG,
    CONTROLLED_STOP
}
