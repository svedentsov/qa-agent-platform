package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.example.ragollama.consciousness.SystemStateBroadcaster;
import com.example.ragollama.consciousness.model.SystemStateEvent;
import com.example.ragollama.optimization.model.WorkflowNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Сервис-исполнитель для динамически сгенерированных рабочих процессов (workflows),
 * представленных в виде направленного ациклического графа (DAG).
 * Интегрирован с L7 "Зеркалом" для трансляции статуса выполнения в реальном времени.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowExecutionService {

    private final ToolRegistryService toolRegistryService;
    private final SystemStateBroadcaster broadcaster;

    /**
     * Выполняет рабочий процесс, описанный в виде графа.
     *
     * @param workflow       Список узлов, описывающих граф.
     * @param initialContext Начальный контекст.
     * @param executionId    Уникальный идентификатор жизненного цикла цели, полученный от L6-оркестратора.
     * @return {@link Mono} с финальным списком результатов всех выполненных узлов.
     */
    public Mono<List<AgentResult>> executeWorkflow(List<WorkflowNode> workflow, AgentContext initialContext, UUID executionId) {
        if (workflow == null || workflow.isEmpty()) {
            return Mono.just(List.of());
        }

        log.info("Начало выполнения workflow с ID: {}", executionId);

        broadcaster.publish(new SystemStateEvent.WorkflowExecutionUpdate(executionId, ExecutionState.Status.RUNNING, workflow, null));

        Map<String, WorkflowNode> nodeMap = workflow.stream().collect(Collectors.toMap(WorkflowNode::id, Function.identity()));
        Map<String, Mono<AgentResult>> memo = new HashMap<>();

        List<Mono<AgentResult>> allNodeMonos = workflow.stream()
                .map(node -> executeNode(node, nodeMap, memo, initialContext, executionId, workflow))
                .toList();

        return Flux.merge(allNodeMonos).collectList()
                .doOnSuccess(results -> {
                    log.info("Workflow {} успешно завершен.", executionId);
                    broadcaster.publish(new SystemStateEvent.WorkflowExecutionUpdate(executionId, ExecutionState.Status.COMPLETED, workflow, null));
                })
                .doOnError(error -> {
                    log.error("Workflow {} завершился с ошибкой.", executionId, error);
                    broadcaster.publish(new SystemStateEvent.WorkflowExecutionUpdate(executionId, ExecutionState.Status.FAILED, workflow, null));
                });
    }

    private Mono<AgentResult> executeNode(
            WorkflowNode node,
            Map<String, WorkflowNode> nodeMap,
            Map<String, Mono<AgentResult>> memo,
            AgentContext initialContext,
            UUID executionId,
            List<WorkflowNode> fullPlan) {

        if (memo.containsKey(node.id())) {
            return memo.get(node.id());
        }

        List<Mono<AgentResult>> dependencyMonos = node.dependencies().stream()
                .map(depId -> nodeMap.get(depId))
                .map(depNode -> executeNode(depNode, nodeMap, memo, initialContext, executionId, fullPlan))
                .toList();

        Mono<AgentResult> currentNodeMono = Mono.defer(() ->
                Mono.when(dependencyMonos)
                        .then(Mono.fromRunnable(() -> {
                            log.info("Все зависимости для узла '{}' выполнены. Запуск...", node.id());
                            broadcaster.publish(new SystemStateEvent.WorkflowExecutionUpdate(executionId, ExecutionState.Status.RUNNING, fullPlan, node.id()));
                        }))
                        .then(Mono.defer(() -> {
                            Map<String, Object> newContextPayload = new HashMap<>(initialContext.payload());
                            dependencyMonos.forEach(depMono ->
                                    depMono.doOnNext(depResult -> newContextPayload.putAll(depResult.details())).block()
                            );
                            newContextPayload.putAll(node.arguments());
                            AgentContext finalContext = new AgentContext(newContextPayload);

                            QaAgent agent = toolRegistryService.getAgent(node.agentName())
                                    .orElseThrow(() -> new IllegalStateException("Агент не найден: " + node.agentName()));

                            return agent.execute(finalContext).subscribeOn(Schedulers.boundedElastic());
                        }))
        ).cache();

        memo.put(node.id(), currentNodeMono);
        return currentNodeMono;
    }
}
