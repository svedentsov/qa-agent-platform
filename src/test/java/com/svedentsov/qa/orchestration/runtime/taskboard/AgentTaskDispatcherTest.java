package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentTaskDispatcherTest {

    @Mock
    private AgentTaskBoardService boardService;

    @Mock
    private AgentRuntimeService runtimeService;

    @Mock
    private AgentTurnContextBuilder contextBuilder;

    @Mock
    private AgentTaskResultReentryService resultReentryService;

    @Test
    void runClaimCompletesTaskWithImmutableRuntimeResult() {
        ObjectMapper objectMapper = new ObjectMapper();
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper);
        AgentTask task = task(objectMapper, Map.of(
                "query", "Analyze flaky checkout tests",
                "modelName", "qa-model"
        ));
        AgentTaskLease lease = lease(task.getId(), "worker-1");
        AgentContext context = new AgentContext(Map.of("query", "Analyze flaky checkout tests"));
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Checkout retries need extra coverage.",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_final_answer")),
                null,
                java.util.List.of()
        );
        AgentTask succeeded = cloneTask(task);
        succeeded.setStatus(AgentTaskStatus.SUCCEEDED);

        when(boardService.heartbeat(task.getId(), "worker-1", Duration.ofSeconds(30))).thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-1")).thenReturn(Mono.just(task));
        when(contextBuilder.build(any(UniversalRequest.class))).thenReturn(Mono.just(context));
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(task.getId())))
                .thenReturn(Mono.just(result));
        when(boardService.complete(eq(task.getId()), eq("worker-1"), any())).thenReturn(Mono.just(succeeded));
        when(resultReentryService.publish(eq(task), eq("worker-1"), eq(result), any())).thenReturn(Mono.empty());

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofSeconds(30)))
                .expectNext(succeeded)
                .verifyComplete();

        ArgumentCaptor<UniversalRequest> requestCaptor = ArgumentCaptor.forClass(UniversalRequest.class);
        verify(contextBuilder).build(requestCaptor.capture());
        assertThat(requestCaptor.getValue().query()).isEqualTo("Analyze flaky checkout tests");
        assertThat(requestCaptor.getValue().mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(requestCaptor.getValue().modelName()).isEqualTo("qa-model");

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(eq(requestCaptor.getValue()), contextCaptor.capture(), eq(task.getId()));
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("requestSource", "agent_task_board")
                .containsEntry("agentTaskId", task.getId().toString())
                .containsEntry("agentTaskWorkerId", "worker-1")
                .containsEntry(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY, "TASK_WORKER")
                .containsEntry("workerOnlyTaskToolsVisible", true)
                .containsEntry("agentTaskResultImmutable", true);

        ArgumentCaptor<Map<String, Object>> resultCaptor = ArgumentCaptor.forClass(Map.class);
        verify(boardService).complete(eq(task.getId()), eq("worker-1"), resultCaptor.capture());
        assertThat(resultCaptor.getValue())
                .containsEntry("immutable", true)
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("finalAnswer", "Checkout retries need extra coverage.")
                .containsEntry("completed", true);
        ArgumentCaptor<AgentTaskExecutionResultPayload> reentryPayloadCaptor =
                ArgumentCaptor.forClass(AgentTaskExecutionResultPayload.class);
        verify(resultReentryService).publish(eq(task), eq("worker-1"), eq(result), reentryPayloadCaptor.capture());
        assertThat(reentryPayloadCaptor.getValue().toMap()).isEqualTo(resultCaptor.getValue());
    }

    @Test
    void runClaimFailsTaskWhenRuntimeErrors() {
        ObjectMapper objectMapper = new ObjectMapper();
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper);
        AgentTask task = task(objectMapper, Map.of("query", "Run durable task"));
        AgentTaskLease lease = lease(task.getId(), "worker-2");
        AgentTask failed = cloneTask(task);
        failed.setStatus(AgentTaskStatus.FAILED);

        when(boardService.heartbeat(task.getId(), "worker-2", Duration.ofMinutes(1))).thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-2")).thenReturn(Mono.just(task));
        when(contextBuilder.build(any(UniversalRequest.class))).thenReturn(Mono.just(new AgentContext(Map.of())));
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(task.getId())))
                .thenReturn(Mono.error(new RuntimeException("runtime exploded")));
        when(boardService.fail(eq(task.getId()), eq("worker-2"), anyString(), any())).thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofMinutes(1)))
                .expectNext(failed)
                .verifyComplete();

        verify(boardService, never()).complete(eq(task.getId()), eq("worker-2"), any());
        ArgumentCaptor<Map<String, Object>> failureCaptor = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(boardService).fail(eq(task.getId()), eq("worker-2"), reasonCaptor.capture(), failureCaptor.capture());
        assertThat(reasonCaptor.getValue())
                .contains("RuntimeException", "diagnostic=runtime-error-")
                .doesNotContain("runtime exploded");
        assertThat(failureCaptor.getValue())
                .containsEntry("immutable", true)
                .containsEntry("status", "FAILED")
                .containsEntry("errorType", "RuntimeException");
        assertThat(failureCaptor.getValue().get("error").toString())
                .contains("diagnostic=runtime-error-")
                .doesNotContain("runtime exploded");
    }

    @Test
    void typedTaskHandlerBypassesGenericAgentRuntime() {
        ObjectMapper objectMapper = new ObjectMapper();
        AgentTaskExecutionHandler typedHandler = org.mockito.Mockito.mock(AgentTaskExecutionHandler.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, objectMapper,
                null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
                List.of(typedHandler), List.of());
        AgentTask task = task(objectMapper, Map.of("query", "Typed workspace task"));
        AgentTaskLease lease = lease(task.getId(), "typed-worker");
        AgentRuntimeResult result = new AgentRuntimeResult(
                "{\"summary\":\"typed\",\"artifacts\":{},\"checks\":{}}",
                false, List.of(), List.of(),
                null,
                java.util.List.of());
        AgentTask succeeded = cloneTask(task);
        succeeded.setStatus(AgentTaskStatus.SUCCEEDED);

        when(typedHandler.supports(task)).thenReturn(true);
        when(typedHandler.execute(task, "typed-worker")).thenReturn(Mono.just(result));
        when(boardService.heartbeat(task.getId(), "typed-worker", Duration.ofSeconds(30)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "typed-worker")).thenReturn(Mono.just(task));
        when(boardService.complete(eq(task.getId()), eq("typed-worker"), any()))
                .thenReturn(Mono.just(succeeded));
        when(resultReentryService.publish(eq(task), eq("typed-worker"), eq(result), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(task, lease), Duration.ofSeconds(30)))
                .expectNext(succeeded)
                .verifyComplete();

        verify(typedHandler).execute(task, "typed-worker");
        verify(contextBuilder, never()).build(any());
        verify(runtimeService, never()).run(any(), any(), any());
    }

    @Test
    void runClaimFailsTaskWhenInputPayloadIsInvalid() {
        ObjectMapper objectMapper = new ObjectMapper();
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper);
        AgentTask task = task(objectMapper, Map.of(
                "query", "Run durable task",
                "fileIds", List.of("bad-file-id")
        ));
        AgentTaskLease lease = lease(task.getId(), "worker-3");
        AgentTask failed = cloneTask(task);
        failed.setStatus(AgentTaskStatus.FAILED);

        when(boardService.heartbeat(task.getId(), "worker-3", Duration.ofMinutes(1))).thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-3")).thenReturn(Mono.just(task));
        when(boardService.fail(
                eq(task.getId()),
                eq("worker-3"),
                anyString(),
                any()
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofMinutes(1)))
                .expectNext(failed)
                .verifyComplete();

        verify(contextBuilder, never()).build(any());
        verify(runtimeService, never()).run(any(), any(), any());
        ArgumentCaptor<Map<String, Object>> failureCaptor = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(boardService).fail(
                eq(task.getId()),
                eq("worker-3"),
                reasonCaptor.capture(),
                failureCaptor.capture()
        );
        assertThat(reasonCaptor.getValue())
                .contains("AgentTaskRuntimeRequestValidationException", "diagnostic=runtime-error-")
                .doesNotContain("fileIds");
        assertThat(failureCaptor.getValue())
                .containsEntry("immutable", true)
                .containsEntry("status", "FAILED")
                .containsEntry("errorType", AgentTaskRuntimeRequestValidationException.FAILURE_TYPE);
        assertThat(failureCaptor.getValue().get("error").toString())
                .contains("diagnostic=runtime-error-")
                .doesNotContain("fileIds");
    }

    @Test
    void runClaimRecordsTrajectoryForBlockedTerminalFailure() {
        ObjectMapper objectMapper = new ObjectMapper();
        AgentRuntimeTrajectoryService trajectoryService = org.mockito.Mockito.mock(AgentRuntimeTrajectoryService.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService,
                runtimeService,
                contextBuilder,
                resultReentryService,
                objectMapper,
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task(objectMapper, Map.of(
                "query", "Run durable task",
                "sessionId", sessionId.toString()
        ));
        AgentTaskLease lease = lease(task.getId(), "worker-4");
        AgentTask blocked = cloneTask(task);
        blocked.setStatus(AgentTaskStatus.BLOCKED);
        blocked.setFailureCount(3);
        blocked.setBlockedReason("RuntimeException: runtime exploded");

        when(boardService.heartbeat(task.getId(), "worker-4", Duration.ofMinutes(1))).thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-4")).thenReturn(Mono.just(task));
        when(contextBuilder.build(any(UniversalRequest.class))).thenReturn(Mono.just(new AgentContext(Map.of())));
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(task.getId())))
                .thenReturn(Mono.error(new RuntimeException("runtime exploded")));
        when(boardService.fail(eq(task.getId()), eq("worker-4"), anyString(), any()))
                .thenReturn(Mono.just(blocked));
        when(trajectoryService.recordTurnBestEffort(eq(sessionId), eq(null), any(), eq(task.getId()), eq(InteractionMode.AGENT), any(), any(), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofMinutes(1)))
                .expectNext(blocked)
                .verifyComplete();

        ArgumentCaptor<List<Map<String, Object>>> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                eq(null),
                any(),
                eq(task.getId()),
                eq(InteractionMode.AGENT),
                eq("Run durable task"),
                org.mockito.ArgumentMatchers.argThat(value -> value != null
                        && value.contains("RuntimeException")
                        && value.contains("diagnostic=runtime-error-")
                        && !value.contains("runtime exploded")),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(1);
        assertThat(traceCaptor.getValue().getFirst())
                .containsEntry("event", "agent_task_board_result_reentered");
    }

    @Test
    void invalidClaimsAreIgnoredWithoutTouchingCollaborators() {
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, new ObjectMapper());
        AgentTask noId = new AgentTask();
        AgentTask valid = new AgentTask();
        valid.setId(UUID.randomUUID());

        StepVerifier.create(dispatcher.runClaim(null, null)).verifyComplete();
        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(null, null), null)).verifyComplete();
        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(noId, new AgentTaskLease()), null))
                .verifyComplete();
        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(valid, null), null)).verifyComplete();
        verify(boardService, never()).markRunning(any(), anyString());
    }

    @Test
    void fencedClaimUsesFencedLifecycleAndDefaultLeaseTtl() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, mapper);
        AgentTask task = task(mapper, Map.of("query", "fenced"));
        AgentTaskLease lease = lease(task.getId(), "worker-fenced");
        lease.setFencingToken(7L);
        AgentRuntimeResult result = new AgentRuntimeResult("done", false, List.of(), List.of(),
        null,
        java.util.List.of());
        AgentTask succeeded = cloneTask(task);
        succeeded.setStatus(AgentTaskStatus.SUCCEEDED);

        when(boardService.heartbeat(task.getId(), "worker-fenced", 7L, Duration.ofMinutes(5)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-fenced", 7L)).thenReturn(Mono.just(task));
        when(contextBuilder.build(any())).thenReturn(Mono.just(new AgentContext(Map.of())));
        when(runtimeService.run(any(), any(), eq(task.getId()))).thenReturn(Mono.just(result));
        when(boardService.complete(eq(task.getId()), eq("worker-fenced"), eq(7L), any()))
                .thenReturn(Mono.just(succeeded));
        when(resultReentryService.publish(eq(task), eq("worker-fenced"), eq(result), any()))
                .thenReturn(Mono.empty());

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), null))
                .expectNext(succeeded)
                .verifyComplete();
        verify(boardService).complete(eq(task.getId()), eq("worker-fenced"), eq(7L), any());
    }

    @Test
    void incompleteRuntimeResultPersistsFailureWithFencingToken() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, mapper);
        AgentTask task = task(mapper, Map.of("query", "incomplete"));
        AgentTaskLease lease = lease(task.getId(), "worker-incomplete");
        lease.setFencingToken(8L);
        AgentRuntimeResult incomplete = AgentRuntimeResult.controlledAnswer("stopped", List.of());
        AgentTask failed = cloneTask(task);
        failed.setStatus(AgentTaskStatus.FAILED);

        when(boardService.heartbeat(task.getId(), "worker-incomplete", 8L, Duration.ofMinutes(5)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-incomplete", 8L)).thenReturn(Mono.just(task));
        when(contextBuilder.build(any())).thenReturn(Mono.just(new AgentContext(Map.of())));
        when(runtimeService.run(any(), any(), eq(task.getId()))).thenReturn(Mono.just(incomplete));
        when(boardService.fail(eq(task.getId()), eq("worker-incomplete"), eq(8L), anyString(), any()))
                .thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(task, lease), Duration.ZERO))
                .expectNext(failed)
                .verifyComplete();
        verify(resultReentryService, never()).publish(any(), any(), any(), any());
    }

    @Test
    void multipleTypedHandlersFailTheClaimInsteadOfChoosingArbitrarily() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskExecutionHandler first = org.mockito.Mockito.mock(AgentTaskExecutionHandler.class);
        AgentTaskExecutionHandler second = org.mockito.Mockito.mock(AgentTaskExecutionHandler.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, mapper,
                null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
                List.of(first, second), List.of());
        AgentTask task = task(mapper, Map.of("query", "ambiguous"));
        AgentTaskLease lease = lease(task.getId(), "worker");
        AgentTask failed = cloneTask(task);
        failed.setStatus(AgentTaskStatus.FAILED);
        when(first.supports(task)).thenReturn(true);
        when(second.supports(task)).thenReturn(true);
        when(boardService.heartbeat(task.getId(), "worker", Duration.ofSeconds(30)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker")).thenReturn(Mono.just(task));
        when(boardService.fail(eq(task.getId()), eq("worker"), anyString(), any()))
                .thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(task, lease), Duration.ofSeconds(30)))
                .expectNext(failed)
                .verifyComplete();
        verify(first, never()).execute(any(), anyString());
        verify(second, never()).execute(any(), anyString());
    }

    @Test
    void specializedResultHandlerOwnsIncompleteAndFailurePersistence() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskExecutionHandler executionHandler = org.mockito.Mockito.mock(AgentTaskExecutionHandler.class);
        AgentTaskExecutionResultHandler resultHandler = org.mockito.Mockito.mock(AgentTaskExecutionResultHandler.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, mapper,
                null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
                List.of(executionHandler), List.of(resultHandler));

        AgentTask task = task(mapper, Map.of("query", "specialized"));
        AgentTaskLease lease = lease(task.getId(), "special-worker");
        AgentTask blocked = cloneTask(task);
        blocked.setStatus(AgentTaskStatus.BLOCKED);
        AgentRuntimeResult incomplete = AgentRuntimeResult.controlledAnswer("stopped", List.of());
        when(executionHandler.supports(task)).thenReturn(true);
        when(executionHandler.execute(task, "special-worker")).thenReturn(Mono.just(incomplete));
        when(resultHandler.supports(task)).thenReturn(true);
        when(resultHandler.persistResult(eq(task), eq("special-worker"), eq(null), eq(incomplete), any()))
                .thenReturn(Mono.just(blocked));
        when(boardService.heartbeat(task.getId(), "special-worker", Duration.ofSeconds(30)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "special-worker")).thenReturn(Mono.just(task));

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(task, lease), Duration.ofSeconds(30)))
                .expectNext(blocked)
                .verifyComplete();
        verify(boardService, never()).fail(any(), anyString(), anyString(), any());

        AgentTask failureTask = task(mapper, Map.of("query", "special failure"));
        AgentTaskLease failureLease = lease(failureTask.getId(), "special-worker");
        AgentTask failed = cloneTask(failureTask);
        failed.setStatus(AgentTaskStatus.FAILED);
        RuntimeException executionError = new RuntimeException("boom");
        when(executionHandler.supports(failureTask)).thenReturn(true);
        when(executionHandler.execute(failureTask, "special-worker")).thenReturn(Mono.error(executionError));
        when(resultHandler.supports(failureTask)).thenReturn(true);
        when(resultHandler.persistFailure(eq(failureTask), eq("special-worker"), eq(null),
                eq(executionError), any())).thenReturn(Mono.just(failed));
        when(boardService.heartbeat(failureTask.getId(), "special-worker", Duration.ofSeconds(30)))
                .thenReturn(Mono.just(failureLease));
        when(boardService.markRunning(failureTask.getId(), "special-worker"))
                .thenReturn(Mono.just(failureTask));

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(failureTask, failureLease), Duration.ofSeconds(30)))
                .expectNext(failed)
                .verifyComplete();
        verify(resultHandler).persistFailure(eq(failureTask), eq("special-worker"), eq(null),
                eq(executionError), any());
    }

    @Test
    void persistenceExceptionIsNeverConvertedIntoOrdinaryTaskFailure() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskExecutionHandler handler = org.mockito.Mockito.mock(AgentTaskExecutionHandler.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
                boardService, runtimeService, contextBuilder, resultReentryService, mapper,
                null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
                List.of(handler), List.of());
        AgentTask task = task(mapper, Map.of("query", "persist"));
        AgentTaskLease lease = lease(task.getId(), "worker");
        AgentTaskResultPersistenceException error =
                new AgentTaskResultPersistenceException("not committed", null);
        when(handler.supports(task)).thenReturn(true);
        when(handler.execute(task, "worker")).thenReturn(Mono.error(error));
        when(boardService.heartbeat(task.getId(), "worker", Duration.ofSeconds(30)))
                .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker")).thenReturn(Mono.just(task));

        StepVerifier.create(dispatcher.runClaim(
                        new AgentTaskClaim(task, lease), Duration.ofSeconds(30)))
                .expectError(AgentTaskResultPersistenceException.class)
                .verify();
        verify(boardService, never()).fail(any(), anyString(), anyString(), any());
    }

    @Test
    void failureTraceAndTrajectoryGuardsCoverNullAndPartialTaskShapes() {
        ObjectMapper mapper = new ObjectMapper();
        AgentRuntimeTrajectoryService trajectory = org.mockito.Mockito.mock(
            AgentRuntimeTrajectoryService.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
            boardService, runtimeService, contextBuilder, resultReentryService, mapper, trajectory,
            new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());

        @SuppressWarnings("unchecked")
        Map<String, Object> nullTrace = (Map<String, Object>) ReflectionTestUtils.invokeMethod(
            dispatcher, "taskBoardFailureTrace", null, null, null, "reason");
        @SuppressWarnings("unchecked")
        Map<String, Object> partialTrace = (Map<String, Object>) ReflectionTestUtils.invokeMethod(
            dispatcher, "taskBoardFailureTrace", new AgentTask(), "worker", Map.of(), "reason");
        @SuppressWarnings("unchecked")
        Map<String, Object> nullDetails = (Map<String, Object>) nullTrace.get("details");
        @SuppressWarnings("unchecked")
        Map<String, Object> partialDetails = (Map<String, Object>) partialTrace.get("details");
        assertThat(nullDetails)
            .containsEntry("taskId", "")
            .containsEntry("boardId", "")
            .containsEntry("status", "")
            .containsEntry("failureCount", 0)
            .containsEntry("blockedReason", "")
            .containsEntry("result", Map.of());
        assertThat(partialDetails)
            .containsEntry("taskId", "")
            .containsEntry("boardId", "")
            .containsEntry("status", "")
            .containsEntry("failureCount", 0);

        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            dispatcher, "hasText", (Object) null)).isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            dispatcher, "hasText", " ")).isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(
            dispatcher, "hasText", "value")).isTrue();

        AgentTask failed = new AgentTask();
        failed.setStatus(AgentTaskStatus.FAILED);
        AgentTask blocked = new AgentTask();
        blocked.setStatus(AgentTaskStatus.BLOCKED);
        assertEmptyTrajectory(dispatcher, null, new AgentTask(), Map.of());
        assertEmptyTrajectory(dispatcher, failed, new AgentTask(), Map.of());
        assertEmptyTrajectory(dispatcher, blocked, new AgentTask(), Map.of());

        AgentTaskDispatcher withoutTrajectory = new AgentTaskDispatcher(
            boardService, runtimeService, contextBuilder, resultReentryService, mapper);
        assertEmptyTrajectory(withoutTrajectory, blocked, new AgentTask(), Map.of());

        dispatcher.configureTelemetry(null);
        dispatcher.configureTelemetry(OrchestrationTelemetry.noop());
    }

    @Test
    void shortLeaseAndSpecializedCompletedResultCoverRemainingDispatchBranches() {
        ObjectMapper mapper = new ObjectMapper();
        AgentTaskExecutionHandler executionHandler = org.mockito.Mockito.mock(
            AgentTaskExecutionHandler.class);
        AgentTaskExecutionResultHandler resultHandler = org.mockito.Mockito.mock(
            AgentTaskExecutionResultHandler.class);
        AgentTaskDispatcher dispatcher = new AgentTaskDispatcher(
            boardService, runtimeService, contextBuilder, resultReentryService, mapper,
            null, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource(),
            List.of(executionHandler), List.of(resultHandler));
        AgentTask task = task(mapper, Map.of("query", "short lease"));
        AgentTaskLease lease = lease(task.getId(), "worker-short");
        lease.setFencingToken(11L);
        AgentRuntimeResult result = new AgentRuntimeResult("done", false, List.of(), List.of(),
        null,
        java.util.List.of());
        AgentTask succeeded = cloneTask(task);
        succeeded.setStatus(AgentTaskStatus.SUCCEEDED);

        when(executionHandler.supports(task)).thenReturn(true);
        when(executionHandler.execute(task, "worker-short")).thenReturn(Mono.just(result));
        when(resultHandler.supports(task)).thenReturn(true);
        when(resultHandler.persistResult(eq(task), eq("worker-short"), eq(11L), eq(result), any()))
            .thenReturn(Mono.just(succeeded));
        when(boardService.heartbeat(task.getId(), "worker-short", 11L, Duration.ofSeconds(1)))
            .thenReturn(Mono.just(lease));
        when(boardService.markRunning(task.getId(), "worker-short", 11L)).thenReturn(Mono.just(task));
        when(resultReentryService.publish(eq(task), eq("worker-short"), eq(result), any()))
            .thenReturn(Mono.empty());

        StepVerifier.create(dispatcher.runClaim(
                new AgentTaskClaim(task, lease), Duration.ofSeconds(1)))
            .expectNext(succeeded)
            .verifyComplete();
        verify(resultReentryService).publish(eq(task), eq("worker-short"), eq(result), any());
    }

    @SuppressWarnings("unchecked")
    private void assertEmptyTrajectory(
        AgentTaskDispatcher dispatcher,
        AgentTask saved,
        AgentTask original,
        Map<String, Object> payload
    ) {
        Mono<Void> result = (Mono<Void>) ReflectionTestUtils.invokeMethod(
            dispatcher, "recordTerminalFailureTrajectory",
            saved, original, "worker", payload, "reason");
        StepVerifier.create(result).verifyComplete();
    }

    private AgentTask task(ObjectMapper objectMapper, Map<String, Object> input) {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setAssignedAgent("root-cause-analyzer");
        task.setCapabilityProfile("AGENT");
        task.setStatus(AgentTaskStatus.CLAIMED);
        task.setInputPayload(writeJson(objectMapper, input));
        task.setTraceId("trace-1");
        task.setFailureCount(0);
        task.setCreatedAt(Instant.now());
        task.setUpdatedAt(Instant.now());
        return task;
    }

    private AgentTask cloneTask(AgentTask source) {
        AgentTask task = new AgentTask();
        task.setId(source.getId());
        task.setBoardId(source.getBoardId());
        task.setAssignedAgent(source.getAssignedAgent());
        task.setCapabilityProfile(source.getCapabilityProfile());
        task.setInputPayload(source.getInputPayload());
        task.setTraceId(source.getTraceId());
        task.setFailureCount(source.getFailureCount());
        task.setCreatedAt(source.getCreatedAt());
        task.setUpdatedAt(source.getUpdatedAt());
        task.setStatus(source.getStatus());
        return task;
    }

    private AgentTaskLease lease(UUID taskId, String workerId) {
        AgentTaskLease lease = new AgentTaskLease();
        lease.setTaskId(taskId);
        lease.setWorkerId(workerId);
        lease.setClaimedAt(Instant.now());
        lease.setHeartbeatAt(Instant.now());
        lease.setExpiresAt(Instant.now().plusSeconds(60));
        return lease;
    }

    private String writeJson(ObjectMapper objectMapper, Map<String, Object> input) {
        try {
            return objectMapper.writeValueAsString(input);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
