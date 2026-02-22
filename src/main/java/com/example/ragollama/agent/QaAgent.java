package com.example.ragollama.agent;

import reactor.core.publisher.Mono;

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
    boolean canHandle(AgentContext context);
    Mono<AgentResult> execute(AgentContext context);
    default boolean requiresApproval() {
        return false;
    }
}
