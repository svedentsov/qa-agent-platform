package com.example.ragollama.agent.orchestration.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.registry.ToolRegistryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Унифицированный, stateless-исполнитель для вычислительных графов (DAG).
 * <p>
 * Является единым "сердцем" системы оркестрации. Его единственная задача —
 * принять {@link ComputableGraph} и выполнить его, управляя зависимостями,
 * параллелизмом и состоянием через объект {@link ExecutionContext}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionEngine {

    private final ToolRegistryService toolRegistryService;

    /**
     * Асинхронно выполняет граф.
     *
     * @param graph          Граф для выполнения.
     * @param initialContext Начальный контекст.
     * @return {@link Mono} с финальным списком результатов всех выполненных узлов.
     */
    public Mono<List<AgentResult>> execute(ComputableGraph graph, AgentContext initialContext) {
        if (graph == null || graph.nodes() == null || graph.nodes().isEmpty()) {
            return Mono.just(List.of());
        }

        ExecutionContext executionContext = new ExecutionContext(
                graph.nodes().stream().collect(java.util.stream.Collectors.toMap(ComputableGraph.Node::id, node -> node)),
                new HashMap<>(), // memoization cache
                initialContext
        );

        // Запускаем выполнение всех узлов и собираем результаты
        List<Mono<AgentResult>> allNodeMonos = graph.nodes().stream()
                .map(node -> executeNode(node, executionContext))
                .toList();

        return Flux.merge(allNodeMonos).collectList();
    }

    /**
     * Рекурсивно выполняет один узел графа, разрешая его зависимости.
     * Использует мемоизацию для предотвращения повторного выполнения.
     *
     * @param node             Узел для выполнения.
     * @param executionContext Текущий контекст выполнения.
     * @return {@link Mono} с результатом работы агента для данного узла.
     */
    private Mono<AgentResult> executeNode(ComputableGraph.Node node, ExecutionContext executionContext) {
        // Мемоизация: если узел уже выполняется или выполнен, возвращаем его Mono
        if (executionContext.memo().containsKey(node.id())) {
            return executionContext.memo().get(node.id());
        }

        // Собираем Mono для всех зависимостей
        List<Mono<AgentResult>> dependencyMonos = node.dependencies().stream()
                .map(depId -> executionContext.nodeMap().get(depId))
                .map(depNode -> executeNode(depNode, executionContext))
                .toList();

        // Создаем и кэшируем Mono для текущего узла
        Mono<AgentResult> currentNodeMono = Mono.defer(() ->
                Mono.when(dependencyMonos) // Дожидаемся завершения всех зависимостей
                        .then(Mono.defer(() -> {
                            log.info("Зависимости для узла '{}' ('{}') выполнены. Запуск...", node.id(), node.agentName());
                            // Собираем обогащенный контекст из результатов зависимостей
                            Map<String, Object> newContextPayload = new HashMap<>(executionContext.initialContext().payload());
                            dependencyMonos.forEach(depMono ->
                                    // .block() здесь безопасен, т.к. Mono.when уже гарантировал их завершение
                                    depMono.doOnNext(depResult -> newContextPayload.putAll(depResult.details())).block()
                            );
                            newContextPayload.putAll(node.arguments());
                            AgentContext finalContext = new AgentContext(newContextPayload);

                            QaAgent agent = toolRegistryService.getAgent(node.agentName())
                                    .orElseThrow(() -> new IllegalStateException("Агент не найден: " + node.agentName()));

                            // Выполняем агента на отдельном планировщике
                            return agent.execute(finalContext).subscribeOn(Schedulers.boundedElastic());
                        }))
        ).cache(); // .cache() - ключевой оператор для мемоизации

        executionContext.memo().put(node.id(), currentNodeMono);
        return currentNodeMono;
    }
}
