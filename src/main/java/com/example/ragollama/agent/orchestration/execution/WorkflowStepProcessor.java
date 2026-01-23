package com.example.ragollama.agent.orchestration.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.registry.ToolRegistryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.Map;

/**
 * Процессор для выполнения одного атомарного шага в динамическом рабочем процессе (workflow).
 * <p>
 * Отвечает за:
 * <ul>
 *     <li>Подготовку контекста для агента.</li>
 *     <li>Проверку необходимости утверждения человеком (Human-in-the-Loop).</li>
 *     <li>Выполнение агента в изолированном планировщике.</li>
 *     <li>Обновление состояния выполнения на основе результата.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowStepProcessor {

    private final ToolRegistryService toolRegistryService;

    /**
     * Результат обработки шага, определяющий дальнейшее поведение оркестратора.
     *
     * @param result         Результат выполнения агента.
     * @param shouldContinue Флаг, указывающий, следует ли продолжать выполнение следующих шагов.
     */
    public record StepProcessingResult(AgentResult result, boolean shouldContinue) {
        static StepProcessingResult cont(AgentResult result) {
            return new StepProcessingResult(result, true);
        }

        static StepProcessingResult stop(AgentResult result) {
            return new StepProcessingResult(result, false);
        }
    }

    /**
     * Выполняет один шаг плана.
     *
     * @param node         Узел графа, описывающий шаг.
     * @param currentState Текущее состояние выполнения.
     * @return {@link Mono} с результатом обработки шага.
     */
    public Mono<StepProcessingResult> processStep(ComputableGraph.Node node, ExecutionState currentState) {
        return Mono.defer(() -> {
            QaAgent agent = resolveAgent(node.agentName());

            // 1. Проверка Human-in-the-Loop
            if (shouldPauseForApproval(agent, currentState)) {
                return handleApprovalRequired(agent, currentState);
            }

            // 2. Подготовка и выполнение
            AgentContext stepContext = prepareContext(node, currentState);

            return agent.execute(stepContext)
                    .subscribeOn(Schedulers.boundedElastic()) // Изоляция агента
                    .map(result -> updateStateAfterExecution(result, currentState));
        });
    }

    private QaAgent resolveAgent(String agentName) {
        return toolRegistryService.getAgent(agentName)
                .orElseThrow(() -> new IllegalArgumentException("Агент '" + agentName + "' не найден в реестре."));
    }

    private boolean shouldPauseForApproval(QaAgent agent, ExecutionState state) {
        // Пауза нужна, если агент требует утверждения и это НЕ возобновление после аппрува
        return agent.requiresApproval() && !state.isResumedAfterApproval();
    }

    private Mono<StepProcessingResult> handleApprovalRequired(QaAgent agent, ExecutionState state) {
        log.info("Шаг {} ('{}') требует утверждения. Приостановка выполнения.",
                state.getCurrentStepIndex(), agent.getName());

        state.setStatus(ExecutionState.Status.PENDING_APPROVAL);

        AgentResult approvalResult = new AgentResult(
                "human-in-the-loop-gate",
                AgentResult.Status.SUCCESS,
                "Требуется утверждение для шага: " + agent.getName(),
                Map.of("executionId", state.getId(), "actionToApprove", agent.getName())
        );

        return Mono.just(StepProcessingResult.stop(approvalResult));
    }

    private AgentContext prepareContext(ComputableGraph.Node node, ExecutionState state) {
        Map<String, Object> stepPayload = new HashMap<>(state.getAccumulatedContext());
        if (node.arguments() != null) {
            stepPayload.putAll(node.arguments());
        }
        return new AgentContext(stepPayload);
    }

    private StepProcessingResult updateStateAfterExecution(AgentResult result, ExecutionState state) {
        // Обновляем накопленный контекст результатами работы агента
        if (result.details() != null) {
            state.getAccumulatedContext().putAll(result.details());
        }

        state.getExecutionHistory().add(result);
        state.setCurrentStepIndex(state.getCurrentStepIndex() + 1);
        state.setResumedAfterApproval(false); // Сбрасываем флаг после успешного шага

        // Логика остановки при ошибке может быть расширена здесь (например, retry policies)
        if (result.status() == AgentResult.Status.FAILURE) {
            log.warn("Агент {} вернул статус FAILURE.", result.agentName());
            // В текущей реализации мы не останавливаемся автоматически, но это точка расширения
        }

        return StepProcessingResult.cont(result);
    }
}
