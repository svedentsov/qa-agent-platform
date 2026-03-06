package com.example.ragollama.tms.application.service.agents.support.prompt.impl;

import com.example.ragollama.tms.application.service.agents.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Обогатитель промпта контекстом проекта и агента.
 * <p>
 * Добавляет в промпт:
 * - Информацию о проекте (название, версия, ID)
 * - Информацию об агенте и выполняемой операции
 * - Метаданные запроса
 */
@Slf4j
@Component
public class ContextEnricher extends AbstractPromptEnricher {

    @Override
    public int getPriority() {
        return CONTEXT_PRIORITY;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        return hasValidContext(context) && 
               (hasProjectContext(context) || hasAgentContext(context));
    }

    private boolean hasAgentContext(EnrichmentContext context) {
        return context.getAgentName() != null || context.getSkillName() != null;
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        StringBuilder enrichment = new StringBuilder();

        // Добавляем контекст проекта
        enrichment.append(formatProjectContext(context));

        // Добавляем контекст агента
        enrichment.append(formatAgentContext(context));

        // Добавляем пользовательский запрос, если есть
        if (context.getUserQuery() != null && !context.getUserQuery().isBlank()) {
            enrichment.append("\n\n## Запрос пользователя\n");
            enrichment.append(context.getUserQuery());
        }

        // Добавляем дополнительные метаданные
        if (context.getMetadata() != null && !context.getMetadata().isEmpty()) {
            enrichment.append("\n\n## Дополнительные данные\n");
            context.getMetadata().forEach((key, value) -> 
                enrichment.append("- ").append(key).append(": ").append(value).append("\n")
            );
        }

        String enrichmentText = enrichment.toString();
        if (enrichmentText.isBlank()) {
            return Mono.just(prompt);
        }

        log.debug("Enriching prompt with context: +{} chars", enrichmentText.length());
        
        // Вставляем обогащение после базового промпта
        return Mono.just(prompt + enrichmentText);
    }
}
