package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
                List.of(Map.of("event", "agent_runtime_final_answer"))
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
        when(boardService.fail(eq(task.getId()), eq("worker-2"), eq("RuntimeException: runtime exploded"), any())).thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofMinutes(1)))
                .expectNext(failed)
                .verifyComplete();

        verify(boardService, never()).complete(eq(task.getId()), eq("worker-2"), any());
        ArgumentCaptor<Map<String, Object>> failureCaptor = ArgumentCaptor.forClass(Map.class);
        verify(boardService).fail(eq(task.getId()), eq("worker-2"), eq("RuntimeException: runtime exploded"), failureCaptor.capture());
        assertThat(failureCaptor.getValue())
                .containsEntry("immutable", true)
                .containsEntry("status", "FAILED")
                .containsEntry("errorType", "RuntimeException")
                .containsEntry("error", "RuntimeException: runtime exploded");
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
                eq("AgentTaskRuntimeRequestValidationException: Входная полезная нагрузка задачи доски некорректна: поле `fileIds` имеет неподдерживаемый формат."),
                any()
        )).thenReturn(Mono.just(failed));

        StepVerifier.create(dispatcher.runClaim(new AgentTaskClaim(task, lease), Duration.ofMinutes(1)))
                .expectNext(failed)
                .verifyComplete();

        verify(contextBuilder, never()).build(any());
        verify(runtimeService, never()).run(any(), any(), any());
        ArgumentCaptor<Map<String, Object>> failureCaptor = ArgumentCaptor.forClass(Map.class);
        verify(boardService).fail(
                eq(task.getId()),
                eq("worker-3"),
                eq("AgentTaskRuntimeRequestValidationException: Входная полезная нагрузка задачи доски некорректна: поле `fileIds` имеет неподдерживаемый формат."),
                failureCaptor.capture()
        );
        assertThat(failureCaptor.getValue())
                .containsEntry("immutable", true)
                .containsEntry("status", "FAILED")
                .containsEntry("errorType", AgentTaskRuntimeRequestValidationException.FAILURE_TYPE);
        assertThat(failureCaptor.getValue().get("error").toString())
                .contains("fileIds");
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
        when(boardService.fail(eq(task.getId()), eq("worker-4"), eq("RuntimeException: runtime exploded"), any()))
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
                eq("RuntimeException: runtime exploded"),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).hasSize(1);
        assertThat(traceCaptor.getValue().getFirst())
                .containsEntry("event", "agent_task_board_result_reentered");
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
