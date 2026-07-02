package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

/**
 * Видимый планировщику снимок возможности в JSON-промпте нативного для модели планировщика.
 *
 * <p>Содержит только поля, нужные для выбора действия; внутренние метаданные,
 * интеграционные детали и сырая полезная нагрузка не раскрываются.</p>
 */
record AgentRuntimePromptCapabilityView(
        String name,
        String type,
        String description,
        boolean requiresApproval,
        boolean available
) {

    AgentRuntimePromptCapabilityView {
        name = textOrEmpty(name);
        type = textOrEmpty(type);
        description = textOrEmpty(description);
    }

    static AgentRuntimePromptCapabilityView from(AgentCapability capability) {
        return new AgentRuntimePromptCapabilityView(
                capability == null ? "" : capability.name(),
                capability == null || capability.type() == null ? "" : capability.type().name(),
                capability == null ? "" : capability.description(),
                capability != null && capability.requiresApproval(),
                capability != null && capability.availability() != null && capability.availability().isAvailable()
        );
    }

    private static String textOrEmpty(String value) {
        return value == null ? "" : value;
    }
}
