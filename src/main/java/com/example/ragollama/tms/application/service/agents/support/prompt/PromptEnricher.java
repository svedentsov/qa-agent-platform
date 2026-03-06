package com.example.ragollama.tms.application.service.agents.support.prompt;

import reactor.core.publisher.Mono;

/**
 * Интерфейс для обогатителей промптов.
 * <p>
 * Использует паттерн Chain of Responsibility для последовательного
 * обогащения промпта различными данными.
 */
public interface PromptEnricher {
    
    /**
     * Проверяет, может ли данный обогатитель обогатить промпт.
     *
     * @param context контекст обогащения
     * @return true если обогатитель может обработать контекст
     */
    boolean canEnrich(EnrichmentContext context);
    
    /**
     * Обогащает базовый промпт дополнительными данными.
     *
     * @param basePrompt базовый промпт
     * @param context    контекст обогащения
     * @return обогащенный промпт
     */
    Mono<String> enrich(String basePrompt, EnrichmentContext context);
    
    /**
     * Возвращает приоритет обогатителя (меньше = раньше).
     * Рекомендуемый порядок:
     * 1. ConstraintEnricher (ограничения)
     * 2. ContextEnricher (контекст проекта)
     * 3. RagEnricher (RAG данные)
     * 4. HistoryEnricher (история)
     * 5. ExampleEnricher (примеры)
     *
     * @return приоритет
     */
    default int getPriority() {
        return 100;
    }
}
