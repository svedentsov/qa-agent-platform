package com.example.ragollama.tms.application.service.agents.core;

/**
 * Домены агентов - определяют набор skills по умолчанию и стратегии обогащения.
 */
public enum AgentDomain {
    SIMILARITY("similarity-detection", "deduplication", "clustering", "recommendation"),
    ANALYSIS("priority-analysis", "review", "smart-tagging"),
    GENERATION("test-case-generation", "checklist-generation"),
    INTEGRATION("jira-integration", "confluence-integration"),
    QUALITY("quality-gate", "review", "test-statistics"),
    ANALYTICS("test-suite-analysis", "test-debt-analysis", "trend-analysis", "test-report"),
    CHAT("chat-intent", "chat-context", "chat-response"),
    UNIVERSAL; // Универсальный домен - skills определяются динамически

    private final String[] defaultSkills;

    AgentDomain(String... defaultSkills) {
        this.defaultSkills = defaultSkills;
    }

    public String[] getDefaultSkills() {
        return defaultSkills;
    }
}
