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
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final List<AgentTaskExecutionHandler> executionHandlers;
    private final List<AgentTaskExecutionResultHandler> resultHandlers;
    private OrchestrationTelemetry telemetry = OrchestrationTelemetry.noop();

    @Autowired(required = false)
    void configureTelemetry(OrchestrationTelemetry telemetry) {
        this.telemetry = telemetry == null ? OrchestrationTelemetry.noop() : telemetry;
    }

    @Autowired
    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            List<AgentTaskExecutionHandler> executionHandlers,
            List<AgentTaskExecutionResultHandler> resultHandlers
    ) {
        this.boardService = boardService;
        this.runtimeService = runtimeService;
        this.contextBuilder = contextBuilder;
        this.resultReentryService = resultReentryService;
        this.objectMapper = objectMapper;
        this.trajectoryService = trajectoryService;
        this.timeSource = timeSource;
        this.idSource = idSource;
        this.executionHandlers = List.copyOf(executionHandlers == null ? List.of() : executionHandlers);
        this.resultHandlers = List.copyOf(resultHandlers == null ? List.of() : resultHandlers);
    }

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            List<AgentTaskExecutionResultHandler> resultHandlers
    ) {
        this(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper,
                trajectoryService, timeSource, idSource, List.of(), resultHandlers);
    }

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper,
                trajectoryService, timeSource, idSource, List.of(), List.of());
    }

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper
    ) {
        this(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper, null,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper,
            @Nullable AgentRuntimeTrajectoryService trajectoryService
    ) {
        this(boardService, runtimeService, contextBuilder, resultReentryService, objectMapper, trajectoryService,
                new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    public Mono<AgentTask> runNext(UUID boardId, String workerId, Duration leaseTtl) {
        return boardService.reclaimStaleLeases(timeSource.now())
                .then(boardService.claimNext(boardId, workerId, leaseTtl)
                        .flatMap(claim -> runClaim(claim, leaseTtl)));
    }

    public Mono<AgentTask> runNext(
            UUID boardId,
            String workerId,
            Duration leaseTtl,
            AgentRuntimeIsolationEnvelope isolationEnvelope
    ) {
        return boardService.reclaimStaleLeases(timeSource.now())
                .then(boardService.claimNext(boardId, workerId, leaseTtl, isolationEnvelope)
                        .flatMap(claim -> runClaim(claim, leaseTtl)));
    }

    public Mono<AgentTask> runClaim(AgentTaskClaim claim, Duration leaseTtl) {
        if (claim == null || claim.task() == null || claim.task().getId() == null || claim.lease() == null) {
            return Mono.empty();
        }
        UUID taskId = claim.task().getId();
        String workerId = AgentTaskBoardDefaults.workerId(claim.lease().getWorkerId());
        Long fencingToken = claim.lease().getFencingToken();
        Duration effectiveLeaseTtl = leaseTtl == null || leaseTtl.isZero() || leaseTtl.isNegative()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        Mono<AgentTaskLease> heartbeat = fencingToken == null
                ? boardService.heartbeat(taskId, workerId, effectiveLeaseTtl)
                : boardService.heartbeat(taskId, workerId, fencingToken, effectiveLeaseTtl);
        Mono<AgentTask> running = fencingToken == null
                ? boardService.markRunning(taskId, workerId)
                : boardService.markRunning(taskId, workerId, fencingToken);
        Mono<AgentTask> execution = heartbeat
                .then(running)
                .flatMap(task -> runTask(task, workerId, fencingToken, effectiveLeaseTtl))
                .onErrorResume(error -> {
                    if (error instanceof AgentTaskResultPersistenceException) {
                        return Mono.error(error);
                    }
                    String reason = errorMessage(error);
                    Map<String, Object> payload = failurePayload(claim.task(), workerId, error);
                    Mono<AgentTask> failure = resultHandler(claim.task())
                            .map(handler -> handler.persistFailure(
                                    claim.task(), workerId, fencingToken, error, payload))
                            .orElseGet(() -> fencingToken == null
                                    ? boardService.fail(taskId, workerId, reason, payload)
                                    : boardService.fail(taskId, workerId, fencingToken, reason, payload));
                    return failure
                            .flatMap(failed -> recordTerminalFailureTrajectory(failed, claim.task(), workerId, payload, reason)
                                    .thenReturn(failed));
                });
        return telemetry.observeMono(OrchestrationTelemetry.Operation.TASK_RUN, taskId.toString(), execution);
    }

    private Mono<AgentTask> runTask(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Duration leaseTtl
    ) {
        Mono<AgentRuntimeResult> runtimeResult = executionHandler(task)
                .map(handler -> handler.execute(task, workerId))
                .orElseGet(() -> genericExecution(task, workerId));
        Mono<AgentTask> execution = runtimeResult
                .flatMap(result -> persistResult(task, workerId, fencingToken, result));
        return runWithLeaseHeartbeat(task, workerId, fencingToken, leaseTtl, execution);
    }

    private Mono<AgentRuntimeResult> genericExecution(AgentTask task, String workerId) {
        UniversalRequest request = request(task);
        AgentTaskInputPayload inputPayload = inputPayload(task);
        return contextBuilder.build(request)
                .map(context -> withTaskMetadata(context, task, workerId, inputPayload))
                .flatMap(context -> runtimeService.run(request, context, task.getId()));
    }

    private Optional<AgentTaskExecutionHandler> executionHandler(AgentTask task) {
        List<AgentTaskExecutionHandler> matches = executionHandlers.stream()
                .filter(handler -> handler.supports(task))
                .toList();
        if (matches.size() > 1) {
            throw new IllegalStateException("Multiple typed task execution handlers matched one task");
        }
        return matches.stream().findFirst();
    }

    private <T> Mono<T> runWithLeaseHeartbeat(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Duration leaseTtl,
            Mono<T> execution
    ) {
        Duration effectiveTtl = leaseTtl == null || leaseTtl.isZero() || leaseTtl.isNegative()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        Duration interval = effectiveTtl.dividedBy(3);
        if (interval.compareTo(Duration.ofSeconds(1)) < 0) {
            interval = Duration.ofSeconds(1);
        }
        Flux<T> leaseGuard = Flux.interval(interval, interval)
                .concatMap(ignored -> fencingToken == null
                        ? boardService.heartbeat(task.getId(), workerId, effectiveTtl)
                        : boardService.heartbeat(task.getId(), workerId, fencingToken, effectiveTtl))
                .thenMany(Flux.never());
        return Flux.merge(execution.flux(), leaseGuard).next()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Agent runtime completed without a durable task result")));
    }

    private Mono<AgentTask> persistResult(AgentTask task, String workerId, Long fencingToken, AgentRuntimeResult result) {
        AgentTaskExecutionResultPayload payload = resultPayload(task, workerId, result);
        Map<String, Object> payloadMap = payload.toMap();
        Optional<AgentTaskExecutionResultHandler> specialized = resultHandler(task);
        if (specialized.isPresent()) {
            return specialized.get().persistResult(task, workerId, fencingToken, result, payloadMap)
                    .flatMap(saved -> result != null && result.completed()
                            ? resultReentryService.publish(task, workerId, result, payload).thenReturn(saved)
                            : recordTerminalFailureTrajectory(
                                    saved, task, workerId, payloadMap,
                                    "Agent runtime did not produce a verified workspace result.")
                            .thenReturn(saved));
        }
        if (result == null || !result.completed()) {
            Mono<AgentTask> failure = fencingToken == null
                    ? boardService.fail(
                            task.getId(), workerId,
                            "Агентский режим не сформировал сохраняемый результат для доски задач.", payloadMap)
                    : boardService.fail(
                            task.getId(), workerId, fencingToken,
                            "Агентский режим не сформировал сохраняемый результат для доски задач.", payloadMap);
            return failure.flatMap(failed -> recordTerminalFailureTrajectory(
                    failed,
                    task,
                    workerId,
                    payloadMap,
                    "Agent runtime did not produce a persisted task board result."
            ).thenReturn(failed));
        }
        Mono<AgentTask> completion = fencingToken == null
                ? boardService.complete(task.getId(), workerId, payloadMap)
                : boardService.complete(task.getId(), workerId, fencingToken, payloadMap);
        return completion
                .flatMap(completed -> resultReentryService.publish(task, workerId, result, payload).thenReturn(completed));
    }

    private Optional<AgentTaskExecutionResultHandler> resultHandler(AgentTask task) {
        return resultHandlers.stream().filter(handler -> handler.supports(task)).findFirst();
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
                idSource.next("task-dispatcher-trace"),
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
        event.put("timestamp", timeSource.now().toString());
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
        return AgentTaskExecutionResultPayload.fromResult(task, workerId, result, timeSource.now());
    }

    private Map<String, Object> failurePayload(AgentTask task, String workerId, Throwable error) {
        Map<String, Object> payload = new LinkedHashMap<>(AgentTaskExecutionResultPayload
                .fromFailure(task, workerId, error, errorMessage(error), timeSource.now())
                .toMap());
        codedFailure(error).ifPresent(failure -> {
            payload.put("failureCode", failure.failureCode());
            payload.put("evaluationDisposition", failure.disposition().name());
        });
        return Map.copyOf(payload);
    }

    private Optional<AgentTaskExecutionHandler.Failure> codedFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof AgentTaskExecutionHandler.Failure failure) {
                return Optional.of(failure);
            }
            current = current.getCause();
        }
        return Optional.empty();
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
