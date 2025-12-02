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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.*;

/**
 * Унифицированный, stateful-сервис оркестрации, являющийся ядром выполнения.
 * <p>
 * Реализует паттерн "Планировщик-Исполнитель", где он выступает в роли
 * исполнителя, а также управляет полным жизненным циклом выполнения задач.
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
                .flatMap(graph -> startExecution(graph, initialContext, null));
    }

    /**
     * Запускает конвейер и возвращает результат последнего выполненного агента.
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
                .flatMap(graph -> startExecution(graph, initialContext, null));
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
        return startExecution(graph, initialContext, null);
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
                                .flatMap(this::continueExecutionFromState)
                                .then();
                    } else {
                        log.warn("Попытка возобновить конвейер {}, который не в статусе PENDING_APPROVAL.", executionId);
                        return Mono.empty();
                    }
                });
    }

    // --- Внутренняя логика выполнения ---

    /**
     * Инициализирует состояние и запускает выполнение графа.
     */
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
     * Продолжает выполнение с текущего состояния, сохраненного в БД.
     * Использует Flux.concatMap для последовательного выполнения шагов.
     */
    private Mono<List<AgentResult>> continueExecutionFromState(ExecutionState state) {
        // Определяем шаги, которые еще нужно выполнить
        List<ComputableGraph.Node> remainingSteps = state.getPlanSteps()
                .subList(state.getCurrentStepIndex(), state.getPlanSteps().size());

        return Flux.fromIterable(remainingSteps)
                .concatMap(node -> processSingleStep(node, state.getId()))
                .takeWhile(StepResult::shouldContinue) // Останавливаем поток, если требуется утверждение или произошла ошибка
                .map(StepResult::result) // Извлекаем AgentResult для итогового списка
                .collectList()
                .flatMap(results -> finalizeExecution(state.getId(), results));
    }

    /**
     * Обрабатывает один шаг плана: проверка условий, выполнение агента, обновление состояния.
     */
    private Mono<StepResult> processSingleStep(ComputableGraph.Node node, UUID executionId) {
        return executionStateRepository.findById(executionId)
                .flatMap(currentState -> {
                    // 1. Получаем агента
                    QaAgent agent = toolRegistryService.getAgent(node.agentName())
                            .orElseThrow(() -> new IllegalArgumentException("Агент '" + node.agentName() + "' не найден."));

                    // 2. Проверка Human-in-the-Loop (если не возобновлено только что)
                    if (agent.requiresApproval() && !currentState.isResumedAfterApproval()) {
                        log.info("Шаг {} ('{}') требует утверждения. Приостановка выполнения.",
                                currentState.getCurrentStepIndex(), agent.getName());

                        currentState.setStatus(ExecutionState.Status.PENDING_APPROVAL);
                        return executionStateRepository.save(currentState)
                                .map(savedState -> {
                                    AgentResult approvalResult = new AgentResult(
                                            "human-in-the-loop-gate",
                                            AgentResult.Status.SUCCESS,
                                            "Требуется утверждение для шага: " + agent.getName(),
                                            Map.of("executionId", savedState.getId(), "actionToApprove", agent.getName())
                                    );
                                    return StepResult.stop(approvalResult);
                                });
                    }

                    // 3. Подготовка контекста
                    Map<String, Object> stepPayload = new HashMap<>(currentState.getAccumulatedContext());
                    stepPayload.putAll(node.arguments());
                    AgentContext stepContext = new AgentContext(stepPayload);

                    // 4. Выполнение агента (изолировано на boundedElastic)
                    return agent.execute(stepContext)
                            .subscribeOn(Schedulers.boundedElastic())
                            .flatMap(result -> {
                                // 5. Обновление состояния после успеха
                                currentState.getAccumulatedContext().putAll(result.details());
                                currentState.getExecutionHistory().add(result);
                                currentState.setCurrentStepIndex(currentState.getCurrentStepIndex() + 1);
                                currentState.setResumedAfterApproval(false); // Сбрасываем флаг

                                // Если агент вернул FAILURE, можно решить, останавливать ли весь план
                                if (result.status() == AgentResult.Status.FAILURE) {
                                    log.warn("Агент {} вернул статус FAILURE. Конвейер может быть остановлен.", agent.getName());
                                    // В текущей логике мы продолжаем, но можно добавить логику остановки
                                }

                                return executionStateRepository.save(currentState)
                                        .thenReturn(StepResult.cont(result));
                            });
                });
    }

    /**
     * Финализирует выполнение: обновляет статус на COMPLETED, если все шаги пройдены.
     */
    private Mono<List<AgentResult>> finalizeExecution(UUID executionId, List<AgentResult> recentResults) {
        return executionStateRepository.findById(executionId)
                .flatMap(state -> {
                    // Если статус PENDING_APPROVAL, мы не завершаем процесс, а возвращаем что есть
                    if (state.getStatus() == ExecutionState.Status.PENDING_APPROVAL) {
                        // Объединяем историю + текущий результат (запрос на утверждение)
                        List<AgentResult> fullHistory = new ArrayList<>(state.getExecutionHistory());
                        fullHistory.addAll(recentResults);
                        // Примечание: recentResults тут содержит только результат Gate-агента, если мы остановились
                        return Mono.just(fullHistory);
                    }

                    // Если дошли до конца плана
                    if (state.getCurrentStepIndex() >= state.getPlanSteps().size()) {
                        state.setStatus(ExecutionState.Status.COMPLETED);
                        return executionStateRepository.save(state)
                                .doOnSuccess(s -> log.info("План для executionId: {} успешно завершен.", s.getId()))
                                .map(ExecutionState::getExecutionHistory);
                    }

                    // Если остановились по другой причине (ошибка), возвращаем накопленную историю
                    return Mono.just(state.getExecutionHistory());
                });
    }

    /**
     * Внутренний класс для управления потоком выполнения.
     */
    private record StepResult(AgentResult result, boolean shouldContinue) {
        static StepResult cont(AgentResult result) {
            return new StepResult(result, true);
        }

        static StepResult stop(AgentResult result) {
            return new StepResult(result, false);
        }
    }
}
