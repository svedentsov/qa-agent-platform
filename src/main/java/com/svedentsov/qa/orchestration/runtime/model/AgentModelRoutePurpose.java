package com.svedentsov.qa.orchestration.runtime.model;

/**
 * Назначение вызова языковой модели внутри агентской среды, используемое для выбора подходящей модели.
 */
public enum AgentModelRoutePurpose {
    PLANNER,
    FINAL_ANSWER,
    RAG,
    CAPABILITY_EXECUTION,
    CUSTOM_AGENT,
    SKILL,
    BACKGROUND_TASK
}
