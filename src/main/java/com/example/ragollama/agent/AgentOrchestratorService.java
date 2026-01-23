package com.example.ragollama.agent;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.agent.orchestration.execution.WorkflowStepProcessor;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.orchestration.planner.StaticPipelinePlanner;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.shared.exception.PipelineContractException;
import com.example.ragollama.shared.exception.ProcessingException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Унифицированный, stateful-сервис оркестрации, являющийся ядром выполнения.
 * <p>
 * Реализует паттерн "Планировщик-Исполнитель", делегируя низкоуровневое выполнение шагов
 * компоненту {@link WorkflowStepProcessor}, а планирование - соответствующим стратегиям.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrchestratorService {

    private final ExecutionStateRepository executionStateRepository;
    private final WorkflowStepProcessor stepProcessor;
    private final ObjectProvider<StaticPipelinePlanner> staticPipelinePlannerProvider;
    private final ObjectProvider<SelfCorrectingPlannerService> selfCorrectingPlannerServiceProvider;

    @PostConstruct
    public void init() {
        log.info("AgentOrchestratorService инициализирован как stateful Execution Engine.");
    }

    /**
     * Асинхронно запускает статический конвейер по его имени.
     */
    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext) {
        log.info("Запрос на запуск статического конвейера: '{}'", pipelineName);
        Map<String, Object> plannerContextPayload = new HashMap<>(initialContext.payload());
        plannerContextPayload.put("pipelineName", pipelineName);
        AgentContext plannerContext = new AgentContext(plannerContextPayload);

        return staticPipelinePlannerProvider.getObject().plan(plannerContext)
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    /**
     * Запускает конвейер и возвращает результат последнего выполненного агента.
     */
    public Mono<AgentResult> invokeAndGetFinalResult(String pipelineName, AgentContext context) {
        return invoke(pipelineName, context)
                .map(results -> {
                    if (results == null || results.isEmpty()) {
                        throw new PipelineContractException("Внутренняя ошибка: конвейер '" + pipelineName + "' не вернул результат.");
                    }
                    return results.getLast();
                });
    }

    /**
     * Асинхронно запускает динамический рабочий процесс (workflow) на основе цели.
     */
    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext) {
        log.info("Запрос на запуск динамического workflow для цели: '{}'", goal);
        return selfCorrectingPlannerServiceProvider.getObject().createWorkflow(goal, initialContext.payload())
                .map(ComputableGraph::new)
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    /**
     * Асинхронно выполняет уже существующий, предопределенный граф.
     */
    public Mono<List<AgentResult>> invokeGraph(ComputableGraph graph, AgentContext initialContext) {
        log.info("Запрос на выполнение предопределенного графа с {} узлами.", graph.nodes().size());
        return startExecution(graph, initialContext, null);
    }

    /**
     * Асинхронно запускает одиночного агента по его имени.
     */
    public Mono<AgentResult> invokeSingle(String agentName, AgentContext context) {
        log.info("Запуск одиночного агента '{}'.", agentName);
        ComputableGraph.Node singleNode = new ComputableGraph.Node(agentName, agentName, Map.of(), List.of());
        ComputableGraph graph = new ComputableGraph(List.of(singleNode));

        return startExecution(graph, context, null)
                .map(results -> {
                    if (results.isEmpty()) {
                        throw new ProcessingException("Одиночный агент '" + agentName + "' не вернул результат.");
                    }
                    return results.getFirst();
                });
    }

    /**
     * Возобновляет выполнение приостановленного графа после утверждения человеком.
     */
    @Transactional
    public Mono<Void> resumeExecution(UUID executionId) {
        log.info("Возобновление выполнения для executionId: {}", executionId);
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.PENDING_APPROVAL) {
                        state.setStatus(ExecutionState.Status.RUNNING);
                        state.setResumedAfterApproval(true);
                        return executionStateRepository.save(state)
                                .flatMap(this::continueExecutionFromState)
                                .then();
                    } else {
                        log.warn("Попытка возобновить конвейер {}, который не в статусе PENDING_APPROVAL.", executionId);
                        return Mono.empty();
                    }
                });
    }

    // --- Внутренняя логика выполнения ---

    private Mono<List<AgentResult>> startExecution(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        ExecutionState initialState = ExecutionState.builder()
                .sessionId(sessionId)
                .status(ExecutionState.Status.RUNNING)
                .planSteps(graph.nodes())
                .accumulatedContext(new HashMap<>(initialContext.payload()))
                .currentStepIndex(0)
                .executionHistory(new ArrayList<>())
                .build();

        return executionStateRepository.save(initialState)
                .doOnSuccess(s -> log.info("Начало выполнения плана для executionId: {}", s.getId()))
                .flatMap(this::continueExecutionFromState);
    }

    /**
     * Продолжает выполнение с текущего состояния.
     * Использует {@link WorkflowStepProcessor} для обработки каждого шага.
     */
    private Mono<List<AgentResult>> continueExecutionFromState(ExecutionState state) {
        List<ComputableGraph.Node> remainingSteps = state.getPlanSteps()
                .subList(state.getCurrentStepIndex(), state.getPlanSteps().size());

        return Flux.fromIterable(remainingSteps)
                // Последовательно выполняем шаги. concatMap обеспечивает порядок.
                .concatMap(node -> executeAndPersistStep(node, state.getId()))
                // Останавливаем поток, если процессор вернул shouldContinue = false (например, нужен аппрув)
                .takeWhile(WorkflowStepProcessor.StepProcessingResult::shouldContinue)
                // Извлекаем AgentResult для итогового списка
                .map(WorkflowStepProcessor.StepProcessingResult::result)
                .collectList()
                .flatMap(results -> finalizeExecution(state.getId(), results));
    }

    /**
     * Выполняет шаг через процессор и сохраняет обновленное состояние в БД.
     */
    private Mono<WorkflowStepProcessor.StepProcessingResult> executeAndPersistStep(ComputableGraph.Node node, UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(currentState ->
                        stepProcessor.processStep(node, currentState)
                                .flatMap(result ->
                                        // Сохраняем измененное состояние в БД после каждого шага
                                        executionStateRepository.save(currentState)
                                                .thenReturn(result)
                                )
                );
    }

    private Mono<List<AgentResult>> finalizeExecution(UUID executionId, List<AgentResult> recentResults) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    if (state.getStatus() == ExecutionState.Status.PENDING_APPROVAL) {
                        List<AgentResult> fullHistory = new ArrayList<>(state.getExecutionHistory());
                        fullHistory.addAll(recentResults);
                        return Mono.just(fullHistory);
                    }

                    if (state.getCurrentStepIndex() >= state.getPlanSteps().size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state)
                                .doOnSuccess(s -> log.info("План для executionId: {} успешно завершен.", s.getId()))
                                .map(ExecutionState::getExecutionHistory);
                    }
                    return Mono.just(state.getExecutionHistory());
                });
    }
}
