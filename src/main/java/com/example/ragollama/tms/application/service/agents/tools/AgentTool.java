package com.example.ragollama.tms.application.service.agents.tools;

import reactor.core.publisher.Mono;

/**
 * Базовый интерфейс для инструментов (Tools), используемых AI-агентами.
 * <p>
 * Tools - это атомарные, детерминированные операции, которые:
 * - Выполняют одну конкретную функцию
 * - Не используют LLM напрямую
 * - Могут быть переиспользованы в разных агентах
 * - Легко тестируются изолированно
 *
 * @param <TInput>  тип входных данных
 * @param <TOutput> тип выходных данных
 */
public interface AgentTool<TInput, TOutput> {

    /**
     * Возвращает уникальное имя инструмента.
     * Используется для регистрации и поиска в ToolRegistry.
     */
    String getName();

    /**
     * Возвращает описание инструмента.
     * Может использоваться для документации и отладки.
     */
    String getDescription();

    /**
     * Выполняет операцию инструмента.
     *
     * @param input входные данные
     * @return Mono с результатом выполнения
     */
    Mono<TOutput> execute(TInput input);
}