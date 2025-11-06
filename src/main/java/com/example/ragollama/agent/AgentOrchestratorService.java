package com.example.ragollama.agent;

import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.dynamic.ExecutionStateRepository;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.orchestration.planner.StaticPipelinePlanner;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.shared.exception.PipelineContractException;
import com.example.ragollama.shared.exception.ProcessingException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Унифицированный, stateful-сервис оркестрации, являющийся ядром выполнения.
 * <p>
 * Реализует паттерн "Планировщик-Исполнитель", где он выступает в роли
 * исполнителя, а также управляет полным жизненным циклом выполнения задач.
 * Использует {@link ObjectProvider} для ленивого разрешения зависимостей
 * и разрыва циклов при старте приложения.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentOrchestratorService {

    private final ExecutionStateRepository executionStateRepository;
    private final ToolRegistryService toolRegistryService;
    private final ObjectProvider<StaticPipelinePlanner> staticPipelinePlannerProvider;
    private final ObjectProvider<SelfCorrectingPlannerService> selfCorrectingPlannerServiceProvider;

    /**
     * Инициализирует сервис после внедрения зависимостей, логируя конфигурацию.
     */
    @PostConstruct
    public void init() {
        log.info("AgentOrchestratorService инициализирован как stateful Execution Engine.");
    }

    /**
     * Асинхронно запускает статический конвейер по его имени.
     *
     * @param pipelineName   Уникальное имя конвейера.
     * @param initialContext Начальный контекст с входными данными.
     * @return {@link Mono}, который по завершении будет содержать полный список
     * результатов от всех выполненных в рамках вызова агентов.
     */
    public Mono<List<AgentResult>> invoke(String pipelineName, AgentContext initialContext) {
        log.info("Запрос на запуск статического конвейера: '{}'", pipelineName);
        Map<String, Object> plannerContextPayload = new HashMap<>(initialContext.payload());
        plannerContextPayload.put("pipelineName", pipelineName);
        AgentContext plannerContext = new AgentContext(plannerContextPayload);

        return staticPipelinePlannerProvider.getObject().plan(plannerContext)
                .flatMap(graph -> executeGraph(graph, initialContext, null));
    }

    /**
     * Запускает конвейер и возвращает результат последнего выполненного агента.
     * <p>
     * Этот метод-фасад упрощает взаимодействие для контроллеров, которым нужен
     * только финальный результат, а не промежуточные шаги.
     *
     * @param pipelineName Имя конвейера.
     * @param context      Входной контекст.
     * @return {@link Mono} с результатом последнего агента.
     * @throws PipelineContractException если конвейер не вернул ни одного результата.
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
     *
     * @param goal           Цель на естественном языке.
     * @param initialContext Начальный контекст.
     * @return {@link Mono} со списком результатов.
     */
    public Mono<List<AgentResult>> invokeWorkflow(String goal, AgentContext initialContext) {
        log.info("Запрос на запуск динамического workflow для цели: '{}'", goal);
        return selfCorrectingPlannerServiceProvider.getObject().createWorkflow(goal, initialContext.payload())
                .map(ComputableGraph::new)
                .flatMap(graph -> executeGraph(graph, initialContext, null));
    }

    /**
     * Асинхронно выполняет уже существующий, предопределенный граф.
     *
     * @param graph          Вычислительный граф.
     * @param initialContext Начальный контекст.
     * @return {@link Mono} со списком результатов.
     */
    public Mono<List<AgentResult>> invokeGraph(ComputableGraph graph, AgentContext initialContext) {
        log.info("Запрос на выполнение предопределенного графа с {} узлами.", graph.nodes().size());
        return executeGraph(graph, initialContext, null);
    }


    /**
     * Асинхронно запускает одиночного агента по его имени.
     *
     * @param agentName Имя одиночного агента.
     * @param context   Контекст для выполнения.
     * @return {@link Mono} с результатом работы одного агента.
     */
    public Mono<AgentResult> invokeSingle(String agentName, AgentContext context) {
        log.info("Запуск одиночного агента '{}'.", agentName);
        ComputableGraph.Node singleNode = new ComputableGraph.Node(agentName, agentName, Map.of(), List.of());
        ComputableGraph graph = new ComputableGraph(List.of(singleNode));

        return executeGraph(graph, context, null)
                .map(results -> {
                    if (results.isEmpty()) {
                        throw new ProcessingException("Одиночный агент '" + agentName + "' не вернул результат.");
                    }
                    return results.getFirst();
                });
    }

    /**
     * Возобновляет выполнение приостановленного графа после утверждения человеком.
     *
     * @param executionId ID выполнения для возобновления.
     * @return {@link Mono<Void>}, сигнализирующий о завершении.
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
                                .flatMap(savedState ->
                                        executeGraphSequentially(savedState, new ArrayList<>(savedState.getExecutionHistory()))
                                                .doOnSuccess(results -> log.info("Возобновленный конвейер {} успешно завершен.", executionId))
                                                .doOnError(error -> log.error("Ошибка при возобновлении конвейера {}", executionId, error))
                                                .then()
                                );
                    } else {
                        log.warn("Попытка возобновить конвейер {}, который не в статусе PENDING_APPROVAL.", executionId);
                        return Mono.empty();
                    }
                });
    }


    private Mono<List<AgentResult>> executeGraph(ComputableGraph graph, AgentContext initialContext, UUID sessionId) {
        ExecutionState state = ExecutionState.builder()
                .sessionId(sessionId)
                .status(ExecutionState.Status.RUNNING)
                .planSteps(graph.nodes())
                .accumulatedContext(new HashMap<>(initialContext.payload()))
                .currentStepIndex(0)
                .build();

        return executionStateRepository.save(state)
                .doOnSuccess(s -> log.info("Начало выполнения плана для executionId: {}", s.getId()))
                .flatMap(s -> executeGraphSequentially(s, new ArrayList<>()));
    }

    private Mono<List<AgentResult>> executeGraphSequentially(ExecutionState state, List<AgentResult> accumulatedResults) {
        if (state.getCurrentStepIndex() >= state.getPlanSteps().size()) {
            state.setStatus(ExecutionState.Status.COMPLETED);
            return executionStateRepository.save(state)
                    .doOnSuccess(s -> log.info("План для executionId: {} успешно завершен.", s.getId()))
                    .thenReturn(accumulatedResults);
        }

        ComputableGraph.Node currentNode = state.getPlanSteps().get(state.getCurrentStepIndex());
        QaAgent agent = toolRegistryService.getAgent(currentNode.agentName())
                .orElseThrow(() -> new IllegalArgumentException("Агент '" + currentNode.agentName() + "' не найден."));

        if (agent.requiresApproval() && !state.isResumedAfterApproval()) {
            log.info("Шаг {} ('{}') требует утверждения. Приостановка выполнения.", state.getCurrentStepIndex(), agent.getName());
            state.setStatus(ExecutionState.Status.PENDING_APPROVAL);
            return executionStateRepository.save(state).map(savedState -> {
                AgentResult approvalResult = new AgentResult(
                        "human-in-the-loop-gate-agent",
                        AgentResult.Status.SUCCESS,
                        "Требуется утверждение для шага: " + agent.getName(),
                        Map.of("executionId", savedState.getId())
                );
                accumulatedResults.add(approvalResult);
                return accumulatedResults;
            });
        }

        return executeNode(currentNode, state)
                .flatMap(result -> {
                    accumulatedResults.add(result);
                    state.getAccumulatedContext().putAll(result.details());
                    state.getExecutionHistory().add(result);
                    state.setCurrentStepIndex(state.getCurrentStepIndex() + 1);
                    state.setResumedAfterApproval(false); // Сбрасываем флаг после выполнения шага
                    return executionStateRepository.save(state)
                            .flatMap(savedState -> executeGraphSequentially(savedState, accumulatedResults));
                });
    }

    private Mono<AgentResult> executeNode(ComputableGraph.Node node, ExecutionState state) {
        Map<String, Object> stepPayload = new HashMap<>(state.getAccumulatedContext());
        stepPayload.putAll(node.arguments());
        AgentContext stepContext = new AgentContext(stepPayload);

        QaAgent agent = toolRegistryService.getAgent(node.agentName())
                .orElseThrow(() -> new IllegalArgumentException("Агент '" + node.agentName() + "' не найден."));

        return agent.execute(stepContext).subscribeOn(Schedulers.boundedElastic());
    }
}
