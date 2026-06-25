package com.svedentsov.qa.agent;

import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowGraphScheduler;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowStepProcessor;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.planner.StaticPipelinePlanner;
import com.svedentsov.qa.optimization.SelfCorrectingPlannerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOrchestratorServiceTest {

    @Mock
    private ExecutionStateRepository executionStateRepository;

    @Mock
    private R2dbcEntityTemplate entityTemplate;

    @Mock
    private WorkflowStepProcessor stepProcessor;

    @Mock
    private StaticPipelinePlanner staticPipelinePlanner;

    @Mock
    private SelfCorrectingPlannerService selfCorrectingPlannerService;

    @Mock
    private WorkflowBudgetService budgetService;

    @Mock
    private WorkflowGraphScheduler graphScheduler;

    @Test
    void cancelExecutionMarksRunningStateAsCancelled() {
        UUID executionId = UUID.randomUUID();
        ExecutionState state = ExecutionState.builder()
                .id(executionId)
                .status(ExecutionState.Status.RUNNING)
                .accumulatedContext(new HashMap<>())
                .executionHistory(new ArrayList<>())
                .currentStepIndex(0)
                .build();
        AgentOrchestratorService service = new AgentOrchestratorService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                selfCorrectingPlannerService,
                budgetService,
                graphScheduler
        );

        when(executionStateRepository.findById(executionId)).thenReturn(Mono.just(state));
        when(executionStateRepository.save(state)).thenReturn(Mono.just(state));

        StepVerifier.create(service.cancelExecution(executionId))
                .verifyComplete();

        assertThat(state.getStatus()).isEqualTo(ExecutionState.Status.CANCELLED);
        assertThat(state.getAccumulatedContext())
                .containsEntry("cancellationRequested", true)
                .containsEntry("cancellationReason", "cancelledByUser");
        assertThat(state.getExecutionHistory())
                .extracting(AgentResult::agentName)
                .containsExactly("workflow-cancellation");
        assertThat(state.getExecutionHistory())
                .extracting(AgentResult::status)
                .containsExactly(AgentResult.Status.FAILURE);
        verify(executionStateRepository).save(state);
    }

    @Test
    void invokeWorkflowAppliesReplannedGraphAfterRecoverableStepFailure() {
        UUID executionId = UUID.randomUUID();
        String goal = "Analyze project risk";
        ComputableGraph.Node badNode = new ComputableGraph.Node("bad-step", "bad-agent", Map.of(), List.of());
        ComputableGraph.Node goodNode = new ComputableGraph.Node("good-step", "good-agent", Map.of(), List.of());
        AgentResult failure = AgentResult.failure("bad-agent", "missing required input");
        AgentResult success = AgentResult.success("good-agent", Map.of("answer", "recovered"));
        AtomicReference<ExecutionState> storedState = new AtomicReference<>();
        AgentOrchestratorService service = new AgentOrchestratorService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                selfCorrectingPlannerService,
                budgetService,
                graphScheduler
        );

        when(selfCorrectingPlannerService.createWorkflow(eq(goal), any()))
                .thenReturn(Mono.just(List.of(badNode)))
                .thenReturn(Mono.just(List.of(goodNode)));
        when(graphScheduler.schedule(any(ComputableGraph.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(budgetService.validatePlan(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Optional.empty());
        when(entityTemplate.insert(any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(0);
            storedState.set(state);
            return Mono.just(state);
        });
        when(executionStateRepository.findById(executionId))
                .thenReturn(Mono.empty())
                .thenAnswer(invocation -> Mono.just(storedState.get()));
        when(executionStateRepository.save(any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(0);
            storedState.set(state);
            return Mono.just(state);
        });
        when(stepProcessor.processStep(eq(badNode), any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(1);
            state.getExecutionHistory().add(failure);
            state.getAccumulatedContext().put("workflowRecoveryAttempts", 1);
            return Mono.just(new WorkflowStepProcessor.StepProcessingResult(failure, false, true));
        });
        when(stepProcessor.processStep(eq(goodNode), any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(1);
            state.getExecutionHistory().add(success);
            state.getAccumulatedContext().put("answer", "recovered");
            state.setCurrentStepIndex(state.getCurrentStepIndex() + 1);
            return Mono.just(new WorkflowStepProcessor.StepProcessingResult(success, true));
        });

        StepVerifier.create(service.invokeWorkflow(goal, new AgentContext(Map.of("mode", "AGENT")), executionId))
                .assertNext(results -> {
                    assertThat(results.subList(0, 2)).containsExactly(failure, success);
                    AgentResult trace = results.getLast();
                    assertThat(trace.agentName()).isEqualTo(AgentOrchestratorService.WORKFLOW_TRACE_AGENT);
                    assertThat(trace.details())
                            .containsEntry("status", ExecutionState.Status.COMPLETED.name())
                            .containsEntry("workflowReplanApplied", true);
                    assertThat((List<?>) trace.details().get("plan")).hasSize(1);
                    assertThat((List<?>) trace.details().get("steps")).hasSize(2);
                })
                .verifyComplete();

        assertThat(storedState.get().getStatus()).isEqualTo(ExecutionState.Status.COMPLETED);
        assertThat(storedState.get().getPlanSteps()).containsExactly(goodNode);
        assertThat(storedState.get().getAccumulatedContext())
                .containsEntry("workflowGoal", goal)
                .containsEntry("workflowReplanApplied", true)
                .containsEntry("answer", "recovered");
    }
}
