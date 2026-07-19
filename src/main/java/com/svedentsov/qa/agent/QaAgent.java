package com.svedentsov.qa.agent;

import reactor.core.publisher.Mono;

import java.util.Map;

public interface QaAgent {
    /**
     * Возвращает имя агента.
     * По умолчанию извлекает из аннотации @AgentMetadata или имени класса.
     */
    default String getName() {
        // Проверяем аннотацию
        AgentMetadata meta = this.getClass().getAnnotation(AgentMetadata.class);
        if (meta != null && meta.name() != null && !meta.name().isEmpty()) {
            return meta.name();
        }
        // Выводим из имени класса
        String className = this.getClass().getSimpleName();
        if (className.endsWith("Agent")) {
            className = className.substring(0, className.length() - 5);
        }
        return className.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase();
    }

    String getDescription();

    /**
     * Declares the payload accepted by this agent as a JSON Schema object.
     *
     * <p>The contract lives next to the implementation so runtime discovery,
     * preflight validation and {@link #canHandle(AgentContext)} cannot silently
     * drift apart. Agents that have not migrated yet keep using the central
     * compatibility catalog.</p>
     */
    default Map<String, Object> getInputSchema() {
        return Map.of();
    }

    boolean canHandle(AgentContext context);

    Mono<AgentResult> execute(AgentContext context);
}
