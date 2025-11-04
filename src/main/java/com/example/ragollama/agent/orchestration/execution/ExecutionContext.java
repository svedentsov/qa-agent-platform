package com.example.ragollama.agent.orchestration.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Контейнер состояния для одного конкретного выполнения графа.
 * <p>
 * Передается между рекурсивными вызовами в {@link ExecutionEngine},
 * делая сам движок полностью stateless и потокобезопасным.
 *
 * @param nodeMap        Карта всех узлов графа для быстрого доступа по ID.
 * @param memo           Кэш (мемоизация) для уже запущенных или выполненных узлов.
 *                       Ключ - ID узла, значение - {@link Mono} с его результатом.
 * @param initialContext Начальный контекст, с которым было запущено выполнение.
 */
public record ExecutionContext(
        Map<String, ComputableGraph.Node> nodeMap,
        Map<String, Mono<AgentResult>> memo,
        AgentContext initialContext
) {
}
