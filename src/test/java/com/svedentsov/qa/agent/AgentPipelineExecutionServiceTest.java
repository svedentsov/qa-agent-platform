package com.svedentsov.qa.agent;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.agent.dynamic.ExecutionState;
import com.svedentsov.qa.agent.dynamic.ExecutionStateContextCodec;
import com.svedentsov.qa.agent.dynamic.ExecutionStateRepository;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowBudgetService;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowGraphScheduler;
import com.svedentsov.qa.agent.orchestration.execution.WorkflowStepProcessor;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.orchestration.planner.StaticPipelinePlanner;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentPipelineExecutionServiceTest {

    @Mock
    private ExecutionStateRepository executionStateRepository;

    @Mock
    private R2dbcEntityTemplate entityTemplate;

    @Mock
    private WorkflowStepProcessor stepProcessor;

    @Mock
    private StaticPipelinePlanner staticPipelinePlanner;

    @Mock
    private WorkflowBudgetService budgetService;

    @Mock
    private WorkflowGraphScheduler graphScheduler;

    @Test
    void parallelSingleAgentCallsUseDistinctRuntimeExecutionCoordinatesWithinOneSession() {
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds firstCorrelation = correlation(sessionId);
        AgentRuntimeCorrelationIds secondCorrelation = correlation(sessionId);
        AgentPipelineExecutionService service = new AgentPipelineExecutionService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                budgetService,
                graphScheduler,
                contextCodec()
        );
        Map<UUID, ExecutionState> inserted = new ConcurrentHashMap<>();

        when(graphScheduler.schedule(any(ComputableGraph.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(budgetService.validatePlan(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Optional.of(AgentResult.failure("budget-gate", "stop after admission")));
        when(executionStateRepository.findById(any(UUID.class))).thenReturn(Mono.empty());
        when(entityTemplate.insert(any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(0);
            if (inserted.putIfAbsent(state.getId(), state) != null) {
                return Mono.error(new IllegalStateException("duplicate execution id"));
            }
            return Mono.just(state);
        });

        AgentContext first = childContext(sessionId, firstCorrelation);
        AgentContext second = childContext(sessionId, secondCorrelation);

        StepVerifier.create(Mono.zip(
                        service.runSingleAgent("read-only-checklist", first),
                        service.runSingleAgent("explainer", second)
                ))
                .assertNext(results -> assertThat(results.getT1().agentName())
                        .isEqualTo("budget-gate"))
                .verifyComplete();

        assertThat(inserted.keySet())
                .containsExactlyInAnyOrder(
                        firstCorrelation.executionId(),
                        secondCorrelation.executionId()
                )
                .doesNotContain(sessionId);
        assertThat(inserted.values())
                .extracting(ExecutionState::getSessionId)
                .containsOnly(sessionId);
    }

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
        AgentPipelineExecutionService service = new AgentPipelineExecutionService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                budgetService,
                graphScheduler,
                contextCodec()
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
                .containsExactly("pipeline-cancellation");
        assertThat(state.getExecutionHistory())
                .extracting(AgentResult::status)
                .containsExactly(AgentResult.Status.FAILURE);
        verify(executionStateRepository).save(state);
    }

    @Test
    void invokeStopsWhenLegacyReplanIsRequested() {
        UUID executionId = UUID.randomUUID();
        String pipelineName = "risk-pipeline";
        ComputableGraph.Node badNode = new ComputableGraph.Node("bad-step", "bad-agent", Map.of(), List.of());
        AgentResult failure = AgentResult.failure("bad-agent", "missing required input");
        AtomicReference<ExecutionState> storedState = new AtomicReference<>();
        AgentPipelineExecutionService service = new AgentPipelineExecutionService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                budgetService,
                graphScheduler,
                contextCodec()
        );

        when(staticPipelinePlanner.plan(any(AgentContext.class)))
                .thenReturn(Mono.just(new ComputableGraph(List.of(badNode))));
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

        StepVerifier.create(service.runPipeline(pipelineName, new AgentContext(Map.of("mode", "AGENT")), executionId))
                .assertNext(results -> {
                    assertThat(results.getFirst()).isEqualTo(failure);
                    assertThat(results.get(1).agentName()).isEqualTo("pipeline-recovery");
                    assertThat(results.get(1).summary()).contains("Dynamic pipeline replanning has been removed");
                    AgentResult trace = results.getLast();
                    assertThat(trace.agentName()).isEqualTo(AgentPipelineExecutionService.PIPELINE_TRACE_AGENT);
                    assertThat(trace.details())
                            .containsEntry("status", ExecutionState.Status.FAILED.name());
                    assertThat((List<?>) trace.details().get("plan")).hasSize(1);
                    assertThat((List<?>) trace.details().get("steps")).hasSize(2);
                })
                .verifyComplete();

        assertThat(storedState.get().getStatus()).isEqualTo(ExecutionState.Status.FAILED);
        assertThat(storedState.get().getPlanSteps()).containsExactly(badNode);
        assertThat(storedState.get().getAccumulatedContext())
                .containsEntry("workflowRecoveryAttempts", 1);
    }

    @Test
    void convertsTypedRuntimeCorrelationToUntrustedJsonSnapshotBeforeInsert() {
        UUID executionId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = correlation(sessionId);
        ComputableGraph.Node node = new ComputableGraph.Node(
                "data-subset-masker",
                "data-subset-masker",
                Map.of(),
                List.of()
        );
        AtomicReference<ExecutionState> inserted = new AtomicReference<>();
        AgentPipelineExecutionService service = new AgentPipelineExecutionService(
                executionStateRepository,
                entityTemplate,
                stepProcessor,
                staticPipelinePlanner,
                budgetService,
                graphScheduler,
                contextCodec()
        );

        when(graphScheduler.schedule(any(ComputableGraph.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(budgetService.validatePlan(any(ComputableGraph.class), any(AgentContext.class)))
                .thenReturn(Optional.empty());
        when(executionStateRepository.findById(executionId))
                .thenAnswer(invocation -> Mono.just(inserted.get()));
        when(entityTemplate.insert(any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(0);
            state.setId(executionId);
            inserted.set(state);
            return Mono.just(state);
        });
        when(stepProcessor.processStep(eq(node), any(ExecutionState.class))).thenAnswer(invocation -> {
            ExecutionState state = invocation.getArgument(1);
            AgentResult result = new AgentResult(
                    "data-subset-masker",
                    AgentResult.Status.SUCCESS,
                    "dry run complete",
                    Map.of("dryRun", true)
            );
            state.getExecutionHistory().add(result);
            state.setCurrentStepIndex(1);
            return Mono.just(new WorkflowStepProcessor.StepProcessingResult(result, true, false));
        });
        when(executionStateRepository.save(any(ExecutionState.class))).thenAnswer(invocation ->
                Mono.just(invocation.getArgument(0))
        );

        Map<String, Object> payload = new HashMap<>();
        payload.put("mode", "AGENT");
        payload.put("dryRun", true);
        payload.put("tableSchema", "CREATE TABLE users(id BIGINT, email TEXT)");
        payload.put("goal", "select one row and mask email");
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);

        StepVerifier.create(service.runGraph(new ComputableGraph(List.of(node)), new AgentContext(
                        sessionId,
                        UUID.randomUUID().toString(),
                        payload
                )))
                .assertNext(results -> assertThat(results)
                        .extracting(AgentResult::summary)
                        .contains("dry run complete"))
                .verifyComplete();

        Object storedCorrelation = inserted.get().getAccumulatedContext()
                .get(AgentRuntimeCorrelationIds.CONTEXT_KEY);
        assertThat(storedCorrelation)
                .isInstanceOf(Map.class)
                .isNotInstanceOf(AgentRuntimeCorrelationIds.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> storedCoordinates = (Map<String, Object>) storedCorrelation;
        assertThat(storedCoordinates)
                .containsEntry("sessionId", correlation.sessionId().toString())
                .containsEntry("runId", correlation.runId().toString())
                .containsEntry("toolCallId", correlation.toolCallId().toString());
    }

    private ExecutionStateContextCodec contextCodec() {
        return new ExecutionStateContextCodec(JsonMapper.builder().findAndAddModules().build());
    }

    private AgentContext childContext(UUID sessionId, AgentRuntimeCorrelationIds correlation) {
        return new AgentContext(
                sessionId,
                UUID.randomUUID().toString(),
                Map.of(
                        "mode", "AGENT",
                        AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation
                )
        );
    }

    private AgentRuntimeCorrelationIds correlation(UUID sessionId) {
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(sessionId),
                                new AgentRuntimeCorrelationIds.BranchId(branchId),
                                new AgentRuntimeCorrelationIds.TurnId(turnId)
                        ),
                        new AgentRuntimeCorrelationIds.TaskId(taskId),
                        new AgentRuntimeCorrelationIds.RunId(runId),
                        new AgentRuntimeCorrelationIds.ExecutionId(executionId),
                        new AgentRuntimeCorrelationIds.WorkspaceId(workspaceId)
                )
                .withNewToolCallId();
    }
}
