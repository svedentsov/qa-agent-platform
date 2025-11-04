package com.example.ragollama.agent.orchestration.planner;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

/**
 * Определяет контракт для "Планировщика".
 * <p>
 * Каждая реализация этого интерфейса отвечает за преобразование
 * высокоуровневой цели или определения в конкретный, исполняемый
 * {@link ComputableGraph}.
 */
@FunctionalInterface
public interface Planner {

    /**
     * Асинхронно создает исполняемый граф на основе контекста.
     *
     * @param context Контекст, содержащий все необходимые данные для планирования
     *                (например, цель на естественном языке или статическое определение).
     * @return {@link Mono}, который по завершении будет содержать {@link ComputableGraph}.
     */
    Mono<ComputableGraph> plan(AgentContext context);
}
