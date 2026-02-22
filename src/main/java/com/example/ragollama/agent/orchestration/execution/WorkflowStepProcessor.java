package com.example.ragollama.agent.orchestration.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.dynamic.ExecutionState;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.registry.ToolRegistryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowStepProcessor {

    private final ToolRegistryService toolRegistryService;
    private final AgentExecutionHistoryService historyService;

    public record StepProcessingResult(AgentResult result, boolean shouldContinue) {
        static StepProcessingResult cont(AgentResult result) {
            return new StepProcessingResult(result, true);
        }

        static StepProcessingResult stop(AgentResult result) {
            return new StepProcessingResult(result, false);
        }
    }

    public Mono<StepProcessingResult> processStep(ComputableGraph.Node node, ExecutionState currentState) {
        return Mono.defer(() -> {
            QaAgent agent = resolveAgent(node.agentName());
            if (shouldPauseForApproval(agent, currentState)) {
                return handleApprovalRequired(agent, currentState);
            }
            AgentContext stepContext = prepareContext(node, currentState);
            
            // Начинаем запись истории выполнения
            String pipelineName = extractPipelineName(currentState);
            UUID executionId = currentState.getId();
            
            return historyService.startExecution(agent.getName(), stepContext.payload(), pipelineName, executionId)
                    .flatMap(historyRecord -> 
                            agent.execute(stepContext)
                                    .subscribeOn(Schedulers.boundedElastic())
                                    .flatMap(result -> 
                                            historyService.completeExecution(historyRecord.getId(), result)
                                                    .thenReturn(updateStateAfterExecution(result, currentState))
                                    )
                                    .onErrorResume(e -> 
                                            historyService.failExecution(historyRecord.getId(), e.getMessage())
                                                    .then(Mono.error(e))
                                    )
                    );
        });
    }
    
    private String extractPipelineName(ExecutionState state) {
        // Извлекаем имя пайплайна из накопленного контекста если есть
        Object pipelineName = state.getAccumulatedContext().get("pipelineName");
        return pipelineName != null ? pipelineName.toString() : null;
    }

    private QaAgent resolveAgent(String agentName) {
        return toolRegistryService.getAgent(agentName)
                .orElseThrow(() -> new IllegalArgumentException("Агент '" + agentName + "' не найден в реестре."));
    }

    private boolean shouldPauseForApproval(QaAgent agent, ExecutionState state) {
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
        if (result.details() != null) {
            state.getAccumulatedContext().putAll(result.details());
        }
        state.getExecutionHistory().add(result);
        state.setCurrentStepIndex(state.getCurrentStepIndex() + 1);
        state.setResumedAfterApproval(false);
        if (result.status() == AgentResult.Status.FAILURE) {
            log.warn("Агент {} вернул статус FAILURE.", result.agentName());
        }
        return StepProcessingResult.cont(result);
    }
}
