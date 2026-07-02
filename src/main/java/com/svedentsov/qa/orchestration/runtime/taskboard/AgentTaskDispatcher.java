package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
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

    public AgentTaskDispatcher(
            AgentTaskBoardService boardService,
            AgentRuntimeService runtimeService,
            AgentTurnContextBuilder contextBuilder,
            AgentTaskResultReentryService resultReentryService,
            ObjectMapper objectMapper
    ) {
        this.boardService = boardService;
        this.runtimeService = runtimeService;
        this.contextBuilder = contextBuilder;
        this.resultReentryService = resultReentryService;
        this.objectMapper = objectMapper;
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
                .onErrorResume(error -> boardService.fail(
                        taskId,
                        workerId,
                        errorMessage(error),
                        failurePayload(claim.task(), workerId, error)
                ));
    }

    private Mono<AgentTask> runTask(AgentTask task, String workerId) {
        UniversalRequest request = request(task);
        return contextBuilder.build(request)
                .map(context -> withTaskMetadata(context, task, workerId))
                .flatMap(context -> runtimeService.run(request, context, task.getId()))
                .flatMap(result -> persistResult(task, workerId, result));
    }

    private Mono<AgentTask> persistResult(AgentTask task, String workerId, AgentRuntimeResult result) {
        AgentTaskExecutionResultPayload payload = resultPayload(task, workerId, result);
        Map<String, Object> payloadMap = payload.toMap();
        if (result == null || result.fallbackToWorkflow() || !hasText(result.finalAnswer())) {
            return boardService.fail(
                    task.getId(),
                    workerId,
                    "Агентский режим не сформировал сохраняемый результат для доски задач.",
                    payloadMap
            );
        }
        return boardService.complete(task.getId(), workerId, payloadMap)
                .flatMap(completed -> resultReentryService.publish(task, workerId, result, payload).thenReturn(completed));
    }

    private UniversalRequest request(AgentTask task) {
        return AgentTaskRuntimeRequestInput.from(task, inputPayload(task), objectMapper).toRequest();
    }

    private AgentContext withTaskMetadata(AgentContext context, AgentTask task, String workerId) {
        return AgentTaskRuntimeContextPayload.from(context, task, workerId).toAgentContext();
    }

    private AgentTaskExecutionResultPayload resultPayload(AgentTask task, String workerId, AgentRuntimeResult result) {
        return AgentTaskExecutionResultPayload.fromResult(task, workerId, result);
    }

    private Map<String, Object> failurePayload(AgentTask task, String workerId, Throwable error) {
        return AgentTaskExecutionResultPayload.fromFailure(task, workerId, error, errorMessage(error)).toMap();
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
