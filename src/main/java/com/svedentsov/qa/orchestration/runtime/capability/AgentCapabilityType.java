package com.svedentsov.qa.orchestration.runtime.capability;

/**
 * Источник или природа возможности, которую планировщик может увидеть в каталоге.
 */
public enum AgentCapabilityType {
    RUNTIME_ACTION,
    SYSTEM_AGENT,
    TOOL_AGENT,
    CUSTOM_AGENT,
    SKILL,
    PIPELINE,
    RAG
}
