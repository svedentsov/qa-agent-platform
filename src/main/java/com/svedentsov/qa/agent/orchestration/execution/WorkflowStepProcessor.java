package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
public class WorkflowStepProcessor {

    private static final Duration DEFAULT_STEP_EXECUTION_TIMEOUT = Duration.ofSeconds(90);

    private final AgentStepPreflightService preflightService;
    private final AgentExecutionHistoryService historyService;
    private final WorkflowBudgetService budgetService;
    private final StepIdempotencyGuard idempotencyGuard;
    private final AgentOutputContractValidator outputContractValidator;
    private final FailurePolicy failurePolicy;
    private final Duration stepExecutionTimeout;

    @Autowired
    public WorkflowStepProcessor(
            AgentStepPreflightService preflightService,
            AgentExecutionHistoryService historyService,
            WorkflowBudgetService budgetService,
            StepIdempotencyGuard idempotencyGuard,
            AgentOutputContractValidator outputContractValidator,
            FailurePolicy failurePolicy
    ) {
        this(
                preflightService,
                historyService,
                budgetService,
                idempotencyGuard,
                outputContractValidator,
                failurePolicy,
                DEFAULT_STEP_EXECUTION_TIMEOUT
        );
    }

    WorkflowStepProcessor(
            AgentStepPreflightService preflightService,
            AgentExecutionHistoryService historyService,
            WorkflowBudgetService budgetService,
            StepIdempotencyGuard idempotencyGuard,
            AgentOutputContractValidator outputContractValidator,
            FailurePolicy failurePolicy,
            Duration stepExecutionTimeout
    ) {
        this.preflightService = preflightService;
        this.historyService = historyService;
        this.budgetService = budgetService;
        this.idempotencyGuard = idempotencyGuard;
        this.outputContractValidator = outputContractValidator;
        this.failurePolicy = failurePolicy;
        this.stepExecutionTimeout = stepExecutionTimeout == null || stepExecutionTimeout.isNegative() || stepExecutionTimeout.isZero()
                ? DEFAULT_STEP_EXECUTION_TIMEOUT
                : stepExecutionTimeout;
    }

    public record StepProcessingResult(AgentResult result, boolean shouldContinue, boolean replanRequested) {
        public StepProcessingResult(AgentResult result, boolean shouldContinue) {
            this(result, shouldContinue, false);
        }

        static StepProcessingResult cont(AgentResult result) {
            return new StepProcessingResult(result, true, false);
        }

        static StepProcessingResult stop(AgentResult result) {
            return new StepProcessingResult(result, false, false);
        }

        static StepProcessingResult replan(AgentResult result) {
            return new StepProcessingResult(result, false, true);
        }
    }

    public Mono<StepProcessingResult> processStep(ComputableGraph.Node node, ExecutionState currentState) {
        return budgetService.validateBeforeStep(currentState)
                .map(result -> Mono.just(registerBlockingResult(
                        node,
                        result,
                        currentState,
                        FailurePolicy.FailureOrigin.BUDGET,
                        null
                )))
                .orElseGet(() -> processStepWithinBudget(node, currentState));
    }

    private Mono<StepProcessingResult> processStepWithinBudget(ComputableGraph.Node node, ExecutionState currentState) {
        AgentStepPreflightResult preflight = preflightService.validate(node, currentState);
        if (!preflight.allowed()) {
            return Mono.just(registerBlockingResult(
                    node,
                    preflight.blockingResult(),
                    currentState,
                    FailurePolicy.FailureOrigin.PREFLIGHT,
                    preflight.definition()
            ));
        }

        QaAgent agent = preflight.agent();
        AgentContext stepContext = preflight.context();

        log.info("Processing step: {}", node.agentName());

        String pipelineName = extractPipelineName(currentState);
        UUID executionId = currentState.getId();

        return historyService.startExecution(agent.getName(), stepContext.payload(), pipelineName, executionId)
                .flatMap(historyRecord ->
                        executeAgentWithRecovery(node, agent, stepContext, currentState, preflight, 0)
                                .doOnNext(result -> log.info("Step completed: {}", node.agentName()))
                                .flatMap(result -> historyService.completeExecution(historyRecord.getId(), result)
                                        .thenReturn(updateStateAfterExecution(
                                                node,
                                                result,
                                                currentState,
                                                stepContext,
                                                preflight.definition()
                                        ))
                                )
                                .onErrorResume(e -> historyService.failExecution(historyRecord.getId(), e.getMessage())
                                        .then(Mono.error(e))
                                )
                );
    }

    private Mono<AgentResult> executeAgentWithRecovery(
            ComputableGraph.Node node,
            QaAgent agent,
            AgentContext stepContext,
            ExecutionState currentState,
            AgentStepPreflightResult preflight,
            int retryAttempt
    ) {
        return agent.execute(stepContext)
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(stepExecutionTimeout)
                .map(result -> outputContractValidator.validate(result, preflight.definition()))
                .onErrorResume(TimeoutException.class, error -> Mono.just(timeoutFailureResult(node, error)))
                .onErrorResume(error -> {
                    log.warn("Step {} failed on attempt {}: {}", node.agentName(), retryAttempt + 1, error.getMessage());
                    FailurePolicy.RecoveryDecision decision = failurePolicy.handleException(
                            node,
                            error,
                            currentState,
                            preflight.definition()
                    );
                    if (decision.action() == FailurePolicy.RecoveryAction.RETRY) {
                        return executeAgentWithRecovery(node, agent, stepContext, currentState, preflight, retryAttempt + 1);
                    }
                    return Mono.just(decision.failureResult());
                });
    }

    private AgentResult timeoutFailureResult(ComputableGraph.Node node, TimeoutException error) {
        String agentName = node.agentName() == null || node.agentName().isBlank()
                ? "workflow-step"
                : node.agentName();
        long timeoutSeconds = Math.max(1, stepExecutionTimeout.toSeconds());
        String message = "Выполнение агента превысило лимит времени: " + timeoutSeconds + " секунд.";
        log.warn("Step {} timed out after {}.", agentName, stepExecutionTimeout);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("error", message);
        details.put("failureType", "STEP_EXECUTION_TIMEOUT");
        details.put("timeoutSeconds", timeoutSeconds);
        details.put("exceptionClass", error.getClass().getName());
        return new AgentResult(agentName, AgentResult.Status.FAILURE, message, details);
    }

    private StepProcessingResult registerBlockingResult(
            ComputableGraph.Node node,
            AgentResult result,
            ExecutionState state,
            FailurePolicy.FailureOrigin origin,
            AgentDefinition definition
    ) {
        state.getExecutionHistory().add(result);
        state.setResumedAfterApproval(false);
        if (result.status() == AgentResult.Status.PENDING) {
            state.setStatus(ExecutionState.Status.PENDING_APPROVAL);
            return StepProcessingResult.stop(result);
        }
        FailurePolicy.RecoveryDecision decision = failurePolicy.handleFailure(node, result, state, definition, origin);
        if (decision.action() == FailurePolicy.RecoveryAction.REPLAN) {
            state.setStatus(ExecutionState.Status.RUNNING);
            return StepProcessingResult.replan(result);
        }
        state.setStatus(ExecutionState.Status.FAILED);
        return StepProcessingResult.stop(result);
    }

    private String extractPipelineName(ExecutionState state) {
        Object pipelineName = state.getAccumulatedContext().get("pipelineName");
        return pipelineName != null ? pipelineName.toString() : null;
    }

    private StepProcessingResult updateStateAfterExecution(
            ComputableGraph.Node node,
            AgentResult result,
            ExecutionState state,
            AgentContext stepContext,
            AgentDefinition definition
    ) {
        idempotencyGuard.recordIfPresent(stepContext, state);
        recordIsolatedOutput(node, result, state);
        promoteNonConflictingOutputs(node, result, state);
        state.getExecutionHistory().add(result);
        state.setCurrentStepIndex(state.getCurrentStepIndex() + 1);
        state.setResumedAfterApproval(false);
        if (result.status() == AgentResult.Status.FAILURE) {
            log.warn("Agent {} returned FAILURE.", result.agentName());
            FailurePolicy.RecoveryDecision decision = failurePolicy.handleFailure(
                    node,
                    result,
                    state,
                    definition,
                    FailurePolicy.FailureOrigin.AGENT_RESULT
            );
            if (decision.action() == FailurePolicy.RecoveryAction.REPLAN) {
                state.setStatus(ExecutionState.Status.RUNNING);
                return StepProcessingResult.replan(result);
            }
            state.setStatus(ExecutionState.Status.FAILED);
            return StepProcessingResult.stop(result);
        }
        return StepProcessingResult.cont(result);
    }

    @SuppressWarnings("unchecked")
    private void recordIsolatedOutput(ComputableGraph.Node node, AgentResult result, ExecutionState state) {
        Map<String, Object> accumulatedContext = state.getAccumulatedContext();
        Object rawSteps = accumulatedContext.get("workflowSteps");
        Map<String, Object> workflowSteps = rawSteps instanceof Map<?, ?>
                ? new LinkedHashMap<>((Map<String, Object>) rawSteps)
                : new LinkedHashMap<>();

        Map<String, Object> stepOutput = new LinkedHashMap<>();
        stepOutput.put("stepId", node.id());
        stepOutput.put("agentName", node.agentName());
        stepOutput.put("status", result.status().name());
        stepOutput.put("summary", result.summary());
        stepOutput.put("details", result.details() == null ? Map.of() : new LinkedHashMap<>(result.details()));
        workflowSteps.put(node.id(), stepOutput);
        accumulatedContext.put("workflowSteps", workflowSteps);
    }

    @SuppressWarnings("unchecked")
    private void promoteNonConflictingOutputs(ComputableGraph.Node node, AgentResult result, ExecutionState state) {
        if (result.details() == null || result.details().isEmpty()) {
            return;
        }

        Map<String, Object> accumulatedContext = state.getAccumulatedContext();
        Object rawConflicts = accumulatedContext.get("workflowOutputConflicts");
        List<Map<String, Object>> conflicts = rawConflicts instanceof List<?>
                ? new ArrayList<>((List<Map<String, Object>>) rawConflicts)
                : new ArrayList<>();

        result.details().forEach((key, value) -> {
            if (!accumulatedContext.containsKey(key)) {
                accumulatedContext.put(key, value);
                return;
            }
            Object existing = accumulatedContext.get(key);
            if (!Objects.equals(existing, value)) {
                Map<String, Object> conflict = new LinkedHashMap<>();
                conflict.put("stepId", node.id());
                conflict.put("agentName", node.agentName());
                conflict.put("key", key);
                conflict.put("existingValue", existing);
                conflict.put("newValue", value);
                conflicts.add(conflict);
            }
        });

        if (!conflicts.isEmpty()) {
            accumulatedContext.put("workflowOutputConflicts", conflicts);
        }
    }
}
