package com.svedentsov.qa.orchestration.runtime;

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
    CALL_RAG,
    FALLBACK_TO_WORKFLOW
}
