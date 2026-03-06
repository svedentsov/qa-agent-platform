package com.example.ragollama.tms.application.service.agents.support.prompt;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;

/**
 * Базовый класс для обогатителей промптов с использованием паттерна Chain of Responsibility.
 * <p>
 * Предоставляет общую функциональность для всех обогатителей:
 * - Приоритет обработки
 * - Проверка возможности обогащения
 * - Логирование
 */
@Slf4j
public abstract class AbstractPromptEnricher implements PromptEnricher {

    /**
     * Приоритет обогатителя (меньше = раньше в цепочке).
     * Рекомендуемые значения:
     * - 100: ContextEnricher (контекст проекта)
     * - 200: ConstraintEnricher (ограничения)
     * - 300: RagEnricher (RAG данные)
     * - 400: HistoryEnricher (история)
     * - 500: ExampleEnricher (примеры)
     */
    protected static final int CONTEXT_PRIORITY = 100;
    protected static final int CONSTRAINT_PRIORITY = 200;
    protected static final int RAG_PRIORITY = 300;
    protected static final int HISTORY_PRIORITY = 400;
    protected static final int EXAMPLE_PRIORITY = 500;

    @Override
    public int getPriority() {
        return 100; // По умолчанию - средний приоритет
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        // По умолчанию - всегда можем обогатить, если есть контекст
        return context != null && isEnabled();
    }

    /**
     * Проверяет, включен ли обогатитель.
     * Переопределите для управления включением/выключением.
     */
    protected boolean isEnabled() {
        return true;
    }

    /**
     * Безопасная обертка для обогащения с обработкой ошибок.
     */
    protected Mono<String> safeEnrich(String prompt, EnrichmentContext context, 
                                      java.util.function.Supplier<Mono<String>> enrichAction) {
        return enrichAction.get()
                .onErrorResume(e -> {
                    logEnrichmentError(e);
                    return Mono.just(prompt);
                });
    }

    /**
     * Логирование ошибок обогащения.
     */
    protected void logEnrichmentError(Throwable e) {
        // Логирование будет добавлено через Lombok @Slf4j в наследниках
    }

    /**
     * Проверяет, содержит ли контекст необходимые данные для обогащения.
     */
    protected boolean hasValidContext(EnrichmentContext context) {
        return context != null;
    }

    /**
     * Проверяет, содержит ли контекст данные о проекте.
     */
    protected boolean hasProjectContext(EnrichmentContext context) {
        return context != null && 
               (context.getProjectId() != null || context.getProjectName() != null);
    }

    /**
     * Проверяет, требуется ли RAG обогащение.
     */
    protected boolean requiresRag(EnrichmentContext context) {
        return context != null && context.isRagEnabled() && 
               context.getKnowledgeDomains() != null && !context.getKnowledgeDomains().isEmpty();
    }

    /**
     * Проверяет, требуется ли история.
     */
    protected boolean requiresHistory(EnrichmentContext context) {
        return context != null && context.isHistoryEnabled() && 
               context.getSessionId() != null;
    }

    /**
     * Проверяет, требуются ли примеры.
     */
    protected boolean requiresExamples(EnrichmentContext context) {
        return context != null && context.isExamplesEnabled();
    }

    /**
     * Форматирует контекст проекта для добавления в промпт.
     */
    protected String formatProjectContext(EnrichmentContext context) {
        if (!hasProjectContext(context)) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n\n## Контекст проекта\n");
        
        if (context.getProjectName() != null) {
            sb.append("- Название проекта: ").append(context.getProjectName()).append("\n");
        }
        if (context.getProjectVersion() != null) {
            sb.append("- Версия: ").append(context.getProjectVersion()).append("\n");
        }
        if (context.getProjectId() != null) {
            sb.append("- ID проекта: ").append(context.getProjectId()).append("\n");
        }
        
        return sb.toString();
    }

    /**
     * Форматирует имя агента и скилла для добавления в промпт.
     */
    protected String formatAgentContext(EnrichmentContext context) {
        if (context == null) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n## Информация об исполнителе\n");
        
        if (context.getAgentName() != null) {
            sb.append("- Агент: ").append(context.getAgentName()).append("\n");
        }
        if (context.getSkillName() != null) {
            sb.append("- Операция: ").append(context.getSkillName()).append("\n");
        }
        if (context.getOperationType() != null) {
            sb.append("- Тип операции: ").append(context.getOperationType()).append("\n");
        }
        
        return sb.toString();
    }
}
