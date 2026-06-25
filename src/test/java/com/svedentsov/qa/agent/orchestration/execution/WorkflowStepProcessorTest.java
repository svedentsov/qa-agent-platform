package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.security.AgentExecutionSafetyPolicy;
import com.svedentsov.qa.agent.registry.model.AgentContract;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.agent.registry.model.AgentLifecycleStatus;
import com.svedentsov.qa.agent.registry.model.AgentPolicy;
import com.svedentsov.qa.agent.registry.model.AgentRuntimeSummary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkflowStepProcessorTest {

    @Mock
    private AgentStepPreflightService preflightService;

    @Mock
    private AgentExecutionHistoryService historyService;

    @Mock
    private QaAgent agent;

    @Test
    void blockingPreflightResultStopsBeforeHistoryAndExecute() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("writer");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        AgentStepPreflightResult rejection = AgentStepPreflightResult.rejected("writer", "blocked by policy");

        when(preflightService.validate(node, state)).thenReturn(rejection);

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.result()).isSameAs(rejection.blockingResult());
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(state.getExecutionHistory()).containsExactly(rejection.blockingResult());
        assertThat(state.getCurrentStepIndex()).isZero();
        verifyNoInteractions(historyService, agent);
    }

    @Test
    void failureResultStopsWorkflowAfterCompletionIsRecorded() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT"));
        AgentResult failure = AgentResult.failure("reader", "agent failed");
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("reader");
        when(agent.execute(context)).thenReturn(Mono.just(failure));
        when(historyService.startExecution(eq("reader"), any(), eq(null), eq(state.getId()))).thenReturn(Mono.just(history));
        when(historyService.completeExecution(history.getId(), failure)).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.result()).isSameAs(failure);
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(state.getCurrentStepIndex()).isEqualTo(1);
        assertThat(state.getExecutionHistory()).containsExactly(failure);
    }

    @Test
    void successResultUpdatesContextAndContinues() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of("mode", "AGENT", "pipelineName", "dynamic-chat"));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT", "input", "value"));
        AgentResult success = AgentResult.success("reader", Map.of("summary", "done"));
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("reader");
        when(agent.execute(context)).thenReturn(Mono.just(success));
        when(historyService.startExecution(eq("reader"), any(), eq("dynamic-chat"), eq(state.getId())))
                .thenReturn(Mono.just(history));
        when(historyService.completeExecution(history.getId(), success)).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isTrue();
                    assertThat(result.result()).isSameAs(success);
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.RUNNING);
        assertThat(state.getCurrentStepIndex()).isEqualTo(1);
        assertThat(state.getAccumulatedContext()).containsEntry("summary", "done");
        assertThat(state.getExecutionHistory()).containsExactly(success);
    }

    @Test
    void successResultStoresIsolatedOutputAndDoesNotOverwriteExistingContextKey() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                "pipelineName", "dynamic-chat",
                "summary", "existing summary"
        ));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT"));
        AgentResult success = AgentResult.success("reader", Map.of(
                "summary", "new summary",
                "risk", "low"
        ));
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("reader");
        when(agent.execute(context)).thenReturn(Mono.just(success));
        when(historyService.startExecution(eq("reader"), any(), eq("dynamic-chat"), eq(state.getId())))
                .thenReturn(Mono.just(history));
        when(historyService.completeExecution(history.getId(), success)).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> assertThat(result.shouldContinue()).isTrue())
                .verifyComplete();

        assertThat(state.getAccumulatedContext())
                .containsEntry("summary", "existing summary")
                .containsEntry("risk", "low");

        @SuppressWarnings("unchecked")
        Map<String, Object> workflowSteps = (Map<String, Object>) state.getAccumulatedContext().get("workflowSteps");
        @SuppressWarnings("unchecked")
        Map<String, Object> stepOutput = (Map<String, Object>) workflowSteps.get("step-1");
        @SuppressWarnings("unchecked")
        Map<String, Object> details = (Map<String, Object>) stepOutput.get("details");
        assertThat(details).containsEntry("summary", "new summary");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> conflicts = (List<Map<String, Object>>) state.getAccumulatedContext()
                .get("workflowOutputConflicts");
        assertThat(conflicts).singleElement()
                .satisfies(conflict -> assertThat(conflict)
                        .containsEntry("stepId", "step-1")
                        .containsEntry("key", "summary")
                        .containsEntry("existingValue", "existing summary")
                        .containsEntry("newValue", "new summary"));
    }

    @Test
    void budgetViolationStopsBeforePreflightHistoryAndExecute() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        state.setCurrentStepIndex(5);

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.result().agentName()).isEqualTo("workflow-budget");
                    assertThat(result.result().summary()).contains("agent call limit");
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(state.getExecutionHistory()).hasSize(1);
        verifyNoInteractions(preflightService, historyService, agent);
    }

    @Test
    void recordsExecutedIdempotencyKeyAfterStepResult() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("writer");
        ExecutionState state = state(Map.of("mode", "AGENT", "pipelineName", "dynamic-chat"));
        AgentContext context = new AgentContext(Map.of(
                "mode", "AGENT",
                StepIdempotencyGuard.WORKFLOW_STEP_IDEMPOTENCY_KEY, "execution:step-1:writer"
        ));
        AgentResult success = AgentResult.success("writer", Map.of("summary", "done"));
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("writer");
        when(agent.execute(context)).thenReturn(Mono.just(success));
        when(historyService.startExecution(eq("writer"), any(), eq("dynamic-chat"), eq(state.getId())))
                .thenReturn(Mono.just(history));
        when(historyService.completeExecution(history.getId(), success)).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> assertThat(result.shouldContinue()).isTrue())
                .verifyComplete();

        assertThat(state.getAccumulatedContext())
                .containsEntry(StepIdempotencyGuard.EXECUTED_IDEMPOTENCY_KEYS, List.of("execution:step-1:writer"));
    }

    @Test
    void retriesTransientExceptionOnceAndRecordsRecoveryTrace() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT"));
        AgentResult success = AgentResult.success("reader", Map.of("summary", "done after retry"));
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("reader");
        when(agent.execute(context))
                .thenReturn(Mono.error(new IOException("temporary timeout")))
                .thenReturn(Mono.just(success));
        when(historyService.startExecution(eq("reader"), any(), eq(null), eq(state.getId()))).thenReturn(Mono.just(history));
        when(historyService.completeExecution(history.getId(), success)).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isTrue();
                    assertThat(result.result()).isSameAs(success);
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.RUNNING);
        assertThat(state.getExecutionHistory()).containsExactly(success);
        assertThat(state.getAccumulatedContext())
                .containsEntry(FailurePolicy.WORKFLOW_RECOVERY_ATTEMPTS_KEY, 1);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> trace = (List<Map<String, Object>>) state.getAccumulatedContext()
                .get(FailurePolicy.WORKFLOW_RECOVERY_TRACE_KEY);
        assertThat(trace).singleElement()
                .satisfies(event -> assertThat(event).containsEntry("action", "RETRY"));
    }

    @Test
    void doesNotRetryTransientExceptionForControlledAgent() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("writer");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT"));
        AgentDefinition definition = controlledDefinition("writer");
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context, definition));
        when(agent.getName()).thenReturn("writer");
        when(agent.execute(context)).thenReturn(Mono.error(new IOException("temporary timeout")));
        when(historyService.startExecution(eq("writer"), any(), eq(null), eq(state.getId()))).thenReturn(Mono.just(history));
        when(historyService.completeExecution(eq(history.getId()), any(AgentResult.class))).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.result().status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.result().summary()).contains("temporary timeout");
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(state.getAccumulatedContext()).doesNotContainKey(FailurePolicy.WORKFLOW_RECOVERY_ATTEMPTS_KEY);
        verify(agent, times(1)).execute(context);
    }

    @Test
    void timedOutAgentStepReturnsControlledFailureWithoutRetry() {
        WorkflowStepProcessor processor = processor(Duration.ofMillis(50));
        ComputableGraph.Node node = node("explainer");
        ExecutionState state = state(Map.of("mode", "AGENT"));
        AgentContext context = new AgentContext(Map.of("mode", "AGENT"));
        AgentExecutionHistory history = AgentExecutionHistory.builder().id(UUID.randomUUID()).build();

        when(preflightService.validate(node, state)).thenReturn(AgentStepPreflightResult.allowed(agent, context));
        when(agent.getName()).thenReturn("explainer");
        when(agent.execute(context)).thenReturn(Mono.never());
        when(historyService.startExecution(eq("explainer"), any(), eq(null), eq(state.getId()))).thenReturn(Mono.just(history));
        when(historyService.completeExecution(eq(history.getId()), any(AgentResult.class))).thenReturn(Mono.just(history));

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.result().status()).isEqualTo(AgentResult.Status.FAILURE);
                    assertThat(result.result().summary()).contains("превысило лимит времени");
                    assertThat(result.result().details())
                            .containsEntry("failureType", "STEP_EXECUTION_TIMEOUT")
                            .containsEntry("timeoutSeconds", 1L);
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(state.getExecutionHistory()).singleElement()
                .satisfies(result -> assertThat(result.summary()).contains("превысило лимит времени"));
        verify(agent, times(1)).execute(context);
    }

    @Test
    void preflightFailureRequestsReplanWhenWorkflowGoalIsAvailable() {
        WorkflowStepProcessor processor = processor();
        ComputableGraph.Node node = node("reader");
        ExecutionState state = state(Map.of(
                "mode", "AGENT",
                FailurePolicy.WORKFLOW_GOAL_KEY, "Analyze risk"
        ));
        AgentStepPreflightResult rejection = AgentStepPreflightResult.rejected("reader", "missing required input");

        when(preflightService.validate(node, state)).thenReturn(rejection);

        StepVerifier.create(processor.processStep(node, state))
                .assertNext(result -> {
                    assertThat(result.shouldContinue()).isFalse();
                    assertThat(result.replanRequested()).isTrue();
                    assertThat(result.result()).isSameAs(rejection.blockingResult());
                })
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.RUNNING);
        assertThat(state.getExecutionHistory()).containsExactly(rejection.blockingResult());
        assertThat(state.getAccumulatedContext())
                .containsEntry(FailurePolicy.WORKFLOW_RECOVERY_ATTEMPTS_KEY, 1);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> trace = (List<Map<String, Object>>) state.getAccumulatedContext()
                .get(FailurePolicy.WORKFLOW_RECOVERY_TRACE_KEY);
        assertThat(trace).singleElement()
                .satisfies(event -> assertThat(event).containsEntry("action", "REPLAN"));
    }

    private WorkflowStepProcessor processor() {
        return processor(Duration.ofSeconds(90));
    }

    private WorkflowStepProcessor processor(Duration stepExecutionTimeout) {
        return new WorkflowStepProcessor(
                preflightService,
                historyService,
                new WorkflowBudgetService(),
                new StepIdempotencyGuard(),
                new AgentOutputContractValidator(),
                new FailurePolicy(new AgentExecutionSafetyPolicy()),
                stepExecutionTimeout
        );
    }

    private ComputableGraph.Node node(String agentName) {
        return new ComputableGraph.Node("step-1", agentName, Map.of(), List.of());
    }

    private ExecutionState state(Map<String, Object> payload) {
        return ExecutionState.builder()
                .id(UUID.randomUUID())
                .status(ExecutionState.Status.RUNNING)
                .planSteps(List.of())
                .accumulatedContext(new HashMap<>(payload))
                .executionHistory(new ArrayList<>())
                .currentStepIndex(0)
                .build();
    }

    private AgentDefinition controlledDefinition(String name) {
        return new AgentDefinition(
                name,
                "Controlled test agent",
                "com.example." + name,
                AgentLevel.L3,
                AgentCategory.INTEGRATIONS,
                List.of(),
                null,
                "1.0.0",
                "platform",
                AgentLifecycleStatus.ACTIVE,
                AgentContract.defaultFor(name),
                new AgentPolicy(true, "HIGH", List.of("WRITE"), List.of(), List.of("external"), List.of("jira")),
                List.of(),
                List.of(),
                true,
                AgentRuntimeSummary.empty(),
                null,
                null,
                null
        );
    }
}
