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

@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionEngine {

    private final ToolRegistryService toolRegistryService;

    public Mono<List<AgentResult>> execute(ComputableGraph graph, AgentContext initialContext) {
        if (graph == null || graph.nodes() == null || graph.nodes().isEmpty()) {
            return Mono.just(List.of());
        }
        ExecutionContext executionContext = new ExecutionContext(
                graph.nodes().stream().collect(Collectors.toMap(ComputableGraph.Node::id, node -> node)),
                new ConcurrentHashMap<>(),
                initialContext
        );
        List<Mono<AgentResult>> allNodeMonos = graph.nodes().stream()
                .map(node -> executeNode(node, executionContext))
                .toList();
        return Flux.merge(allNodeMonos).collectList();
    }

    private Mono<AgentResult> executeNode(ComputableGraph.Node node, ExecutionContext executionContext) {
        return executionContext.memo().computeIfAbsent(node.id(), nodeId -> {
            List<Mono<AgentResult>> dependencyMonos = node.dependencies().stream()
                    .map(depId -> executionContext.nodeMap().get(depId))
                    .map(depNode -> executeNode(depNode, executionContext))
                    .toList();
            return Flux.merge(dependencyMonos)
                    .collectList()
                    .flatMap(dependencyResults -> {
                        log.info("Зависимости для узла '{}' ('{}') выполнены. Подготовка контекста...", node.id(), node.agentName());
                        Map<String, Object> aggregatedPayload = new HashMap<>(executionContext.initialContext().payload());
                        dependencyResults.forEach(result -> aggregatedPayload.putAll(result.details()));
                        aggregatedPayload.putAll(node.arguments());
                        AgentContext finalContext = new AgentContext(aggregatedPayload);
                        return Mono.defer(() -> {
                            QaAgent agent = toolRegistryService.getAgent(node.agentName())
                                    .orElseThrow(() -> new IllegalStateException("Агент не найден: " + node.agentName()));
                            return agent.execute(finalContext)
                                    .subscribeOn(Schedulers.boundedElastic());
                        });
                    })
                    .cache();
        });
    }
}
