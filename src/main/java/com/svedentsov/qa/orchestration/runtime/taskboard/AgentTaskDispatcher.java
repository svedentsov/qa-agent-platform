package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Запускает отдельную задачу доски через агентскую среду и публикует результат обратно в чат при наличии контекста повторного входа.
 *
 * <p>Диспетчер нормализует JSON-полезную нагрузку задачи в запрос агентской среды, строит изоляционный контекст и
 * оставляет владение статусами и временными блокировками в {@link AgentTaskBoardService}.</p>
 */
@Service
public class AgentTaskDispatcher {

    private final AgentTaskBoardService boardService;
    private final AgentRuntimeService runtimeService;
    private final AgentTurnContextBuilder contextBuilder;
    private final AgentTaskResultReentryService resultReentryService;
    private final ObjectMapper objectMapper;
    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;

    @Autowired
    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this.boardService = boardService;
        this.runtimeService = runtimeService;
        this.contextBuilder = contextBuilder;
        this.resultReentryService = resultReentryService;
        this.objectMapper = objectMapper;
        this.trajectoryService = trajectoryService;
    }

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper
    ) {
        this(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper, null);
    }

    public Mono<AgentTask> runNext(UUID boardId, String workerId, Duration leaseTtl) {
        return boardService.reclaimStaleLeases(Instant.now())
                .then(boardService.claimNext(boardId, workerId, leaseTtl)
                        .flatMap(claim -> runClaim(claim, leaseTtl)));
    }

    public Mono<AgentTask> runNext(
            UUID boardId,
            String workerId,
            Duration leaseTtl,
            AgentRuntimeIsolationEnvelope isolationEnvelope
    ) {
        return boardService.reclaimStaleLeases(Instant.now())
                .then(boardService.claimNext(boardId, workerId, leaseTtl, isolationEnvelope)
                        .flatMap(claim -> runClaim(claim, leaseTtl)));
    }

    public Mono<AgentTask> runClaim(AgentTaskClaim claim, Duration leaseTtl) {
        if (claim == null || claim.task() == null || claim.task().getId() == null || claim.lease() == null) {
            return Mono.empty();
        }
        UUID taskId = claim.task().getId();
        String workerId = AgentTaskBoardDefaults.workerId(claim.lease().getWorkerId());
        Duration effectiveLeaseTtl = leaseTtl == null || leaseTtl.isZero() || leaseTtl.isNegative()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        return boardService.heartbeat(taskId, workerId, effectiveLeaseTtl)
                .then(boardService.markRunning(taskId, workerId))
                .flatMap(task -> runTask(task, workerId))
                .onErrorResume(error -> {
                    String reason = errorMessage(error);
                    Map<String, Object> payload = failurePayload(claim.task(), workerId, error);
                    return boardService.fail(taskId, workerId, reason, payload)
                            .flatMap(failed -> recordTerminalFailureTrajectory(failed, claim.task(), workerId, payload, reason)
                                    .thenReturn(failed));
                });
    }

    private Mono<AgentTask> runTask(AgentTask task, String workerId) {
        UniversalRequest request = request(task);
        AgentTaskInputPayload inputPayload = inputPayload(task);
        return contextBuilder.build(request)
                .map(context -> withTaskMetadata(context, task, workerId, inputPayload))
                .flatMap(context -> runtimeService.run(request, context, task.getId()))
                .flatMap(result -> persistResult(task, workerId, result));
    }

    private Mono<AgentTask> persistResult(AgentTask task, String workerId, AgentRuntimeResult result) {
        AgentTaskExecutionResultPayload payload = resultPayload(task, workerId, result);
        Map<String, Object> payloadMap = payload.toMap();
        if (result == null || !result.completed()) {
            return boardService.fail(
                    task.getId(),
                    workerId,
                    "Агентский режим не сформировал сохраняемый результат для доски задач.",
                    payloadMap
            ).flatMap(failed -> recordTerminalFailureTrajectory(
                    failed,
                    task,
                    workerId,
                    payloadMap,
                    "Agent runtime did not produce a persisted task board result."
            ).thenReturn(failed));
        }
        return boardService.complete(task.getId(), workerId, payloadMap)
                .flatMap(completed -> resultReentryService.publish(task, workerId, result, payload).thenReturn(completed));
    }

    private Mono<Void> recordTerminalFailureTrajectory(
            AgentTask savedTask,
            AgentTask originalTask,
            String workerId,
            Map<String, Object> payload,
            String reason
    ) {
        if (trajectoryService == null || savedTask == null || savedTask.getStatus() != AgentTaskStatus.BLOCKED) {
            return Mono.empty();
        }
        UUID sessionId = explicitSessionId(originalTask);
        if (sessionId == null) {
            return Mono.empty();
        }
        String safeReason = AgentRuntimeRedactor.redactText(reason);
        return trajectoryService.recordTurnBestEffort(
                sessionId,
                null,
                UUID.randomUUID(),
                savedTask.getId(),
                InteractionMode.AGENT,
                AgentRuntimeRedactor.redactText(inputQuery(originalTask)),
                safeReason,
                AgentRuntimeJsonTracePayload.redactedCopy(List.of(taskBoardFailureTrace(savedTask, workerId, payload, safeReason)))
        );
    }

    private Map<String, Object> taskBoardFailureTrace(
            AgentTask task,
            String workerId,
            Map<String, Object> payload,
            String reason
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskId", task == null || task.getId() == null ? "" : task.getId().toString());
        details.put("boardId", task == null || task.getBoardId() == null ? "" : task.getBoardId().toString());
        details.put("workerId", AgentRuntimeRedactor.redactText(workerId));
        details.put("status", task == null || task.getStatus() == null ? "" : task.getStatus().name());
        details.put("failureCount", task == null || task.getFailureCount() == null ? 0 : task.getFailureCount());
        details.put("blockedReason", task == null ? "" : AgentRuntimeRedactor.redactText(task.getBlockedReason()));
        details.put("reason", reason);
        details.put("result", payload == null ? Map.of() : AgentRuntimeRedactor.redactMap(payload));

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED);
        event.put("message", "Task board terminal failure recorded for post-run review.");
        event.put("timestamp", Instant.now().toString());
        event.put("details", details);
        return event;
    }

    private UniversalRequest request(AgentTask task) {
        return AgentTaskRuntimeRequestInput.from(task, inputPayload(task), objectMapper).toRequest();
    }

    private AgentContext withTaskMetadata(
            AgentContext context,
            AgentTask task,
            String workerId,
            AgentTaskInputPayload inputPayload
    ) {
        return AgentTaskRuntimeContextPayload.from(context, task, workerId, inputPayload).toAgentContext();
    }

    private AgentTaskExecutionResultPayload resultPayload(AgentTask task, String workerId, AgentRuntimeResult result) {
        return AgentTaskExecutionResultPayload.fromResult(task, workerId, result);
    }

    private Map<String, Object> failurePayload(AgentTask task, String workerId, Throwable error) {
        return AgentTaskExecutionResultPayload.fromFailure(task, workerId, error, errorMessage(error)).toMap();
    }

    private UUID explicitSessionId(AgentTask task) {
        try {
            return inputPayload(task).sessionId();
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private String inputQuery(AgentTask task) {
        return inputPayload(task).queryOrAssignedAgent(task);
    }

    private AgentTaskInputPayload inputPayload(AgentTask task) {
        try {
            return AgentTaskInputPayload.fromTask(task, objectMapper);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось разобрать входную полезную нагрузку задачи.", error);
        }
    }

    private String errorMessage(Throwable error) {
        return AgentRuntimeLogSanitizer.errorSummary(error);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
