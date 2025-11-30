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
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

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

        // Используем ConcurrentHashMap для memoization, так как доступ может быть параллельным
        ExecutionContext executionContext = new ExecutionContext(
                graph.nodes().stream().collect(Collectors.toMap(ComputableGraph.Node::id, node -> node)),
                new ConcurrentHashMap<>(),
                initialContext
        );

        // Запускаем выполнение всех узлов и собираем результаты.
        // Flux.merge запускает подписки немедленно (eager execution).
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
        // Мемоизация: если узел уже выполняется или выполнен, возвращаем его кэшированный Mono.
        // computeIfAbsent гарантирует атомарность создания Mono.
        return executionContext.memo().computeIfAbsent(node.id(), nodeId -> {

            // 1. Разрешаем зависимости: получаем Mono для каждого родительского узла
            List<Mono<AgentResult>> dependencyMonos = node.dependencies().stream()
                    .map(depId -> executionContext.nodeMap().get(depId))
                    .map(depNode -> executeNode(depNode, executionContext))
                    .toList();

            // 2. Агрегируем результаты зависимостей и запускаем текущий узел
            return Flux.merge(dependencyMonos)
                    .collectList() // Ждем завершения всех зависимостей и собираем их результаты
                    .flatMap(dependencyResults -> {
                        log.info("Зависимости для узла '{}' ('{}') выполнены. Подготовка контекста...", node.id(), node.agentName());

                        // Собираем обогащенный контекст: Initial + Results form dependencies + Node arguments
                        Map<String, Object> aggregatedPayload = new HashMap<>(executionContext.initialContext().payload());
                        dependencyResults.forEach(result -> aggregatedPayload.putAll(result.details()));
                        aggregatedPayload.putAll(node.arguments());

                        AgentContext finalContext = new AgentContext(aggregatedPayload);

                        return Mono.defer(() -> {
                            QaAgent agent = toolRegistryService.getAgent(node.agentName())
                                    .orElseThrow(() -> new IllegalStateException("Агент не найден: " + node.agentName()));

                            // Выполняем агента на отдельном планировщике, чтобы изолировать бизнес-логику
                            return agent.execute(finalContext)
                                    .subscribeOn(Schedulers.boundedElastic());
                        });
                    })
                    // Кэшируем результат (и успех, и ошибку), чтобы переиспользовать его для других узлов,
                    // зависящих от этого.
                    .cache();
        });
    }
}
