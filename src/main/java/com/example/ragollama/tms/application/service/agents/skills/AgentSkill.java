package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

/**
 * Базовый интерфейс для навыков (Skills), используемых AI-агентами.
 * <p>
 * Skills - это составные операции, которые:
 * - Комбинируют несколько Tools
 * - Могут использовать LLM для анализа
 * - Решают определённую бизнес-задачу
 * - Могут быть переиспользованы в разных агентах
 *
 * @param <TContext> тип контекста выполнения
 * @param <TResult>  тип результата
 */
public interface AgentSkill<TContext, TResult> {

    /**
     * Возвращает уникальное имя навыка.
     */
    String getName();

    /**
     * Возвращает описание навыка.
     */
    String getDescription();

    /**
     * Возвращает множество имён инструментов, необходимых для работы навыка.
     */
    Set<String> getRequiredTools();

    /**
     * Выполняет навык.
     *
     * @param context контекст выполнения
     * @param tools   доступные инструменты
     * @return Mono с результатом выполнения
     */
    Mono<TResult> execute(TContext context, Map<String, AgentTool<?, ?>> tools);

    /**
     * Проверяет, все ли необходимые инструменты доступны.
     */
    default boolean hasRequiredTools(Map<String, AgentTool<?, ?>> availableTools) {
        return getRequiredTools().stream()
                .allMatch(availableTools::containsKey);
    }

    /**
     * Возвращает список отсутствующих инструментов.
     */
    default Set<String> getMissingTools(Map<String, AgentTool<?, ?>> availableTools) {
        return getRequiredTools().stream()
                .filter(name -> !availableTools.containsKey(name))
                .collect(java.util.stream.Collectors.toSet());
    }
}