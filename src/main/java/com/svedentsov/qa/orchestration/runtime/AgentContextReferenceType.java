package com.svedentsov.qa.orchestration.runtime;

/**
 * Типы ссылок только для чтения, которые агент может видеть вместо полного сырого контента.
 */
public enum AgentContextReferenceType {
    FILE,
    KNOWLEDGE_PAGE,
    URL,
    SESSION,
    TASK_RESULT,
    ARTIFACT,
    TRAJECTORY,
    GIT_DIFF,
    TMS_TEST_CASE,
    INLINE_CONTEXT
}
