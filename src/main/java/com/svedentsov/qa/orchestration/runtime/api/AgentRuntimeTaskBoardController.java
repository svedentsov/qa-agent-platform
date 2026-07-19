package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardRequest;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskDispatcher;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskRequest;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.api.AgentRuntimeApiSupport.isolationEnvelope;

/**
 * HTTP API для сохраняемых досок задач агентского runtime.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Сохраняемые доски задач агентского режима")
public class AgentRuntimeTaskBoardController {

    private final AgentTaskBoardService taskBoardService;
    private final AgentTaskDispatcher taskDispatcher;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/task-boards")
    @Operation(summary = "Получить список видимых сохраняемых досок задач агентского режима")
    public Flux<AgentTaskBoardApiDtos.Board> taskBoards(
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) UUID sessionId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        int effectiveLimit = Math.max(1, Math.min(limit, 200));
        return isolationEnvelope(sessionId)
                .flatMapMany(isolation -> taskBoardService.listBoards(tenantId, projectId)
                        .concatMap(board -> taskBoardService.requireBoardAccess(board.getId(), isolation)
                                .thenReturn(board)
                                .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                        .take(effectiveLimit)
                        .map(AgentTaskBoardApiDtos.Board::from));
    }

    @PostMapping("/task-boards")
    @Operation(summary = "Создать сохраняемую доску задач агентского режима")
    public Mono<AgentTaskBoardApiDtos.Board> createTaskBoard(@RequestBody(required = false) AgentTaskBoardRequest request) {
        return scopeAuthorizer.verifyAtLeastOneScope(
                        request == null ? null : request.tenantId(),
                        request == null ? null : request.projectId(),
                        request == null ? null : request.sessionId()
                )
                .then(Mono.defer(() -> taskBoardService.createBoard(request)))
                .map(AgentTaskBoardApiDtos.Board::from);
    }

    @GetMapping("/task-boards/{boardId}")
    @Operation(summary = "Получить снимок сохраняемой доски задач с задачами и арендами")
    public Mono<AgentTaskBoardApiDtos.Snapshot> taskBoardSnapshot(
            @PathVariable UUID boardId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return requireBoardAccess(boardId, sessionId)
                .flatMap(board -> Mono.zip(
                                taskBoardService.listTasks(boardId).collectList(),
                                taskBoardService.listLeases(boardId).collectList()
                        )
                        .map(tuple -> AgentTaskBoardApiDtos.Snapshot.from(board, tuple.getT1(), tuple.getT2())));
    }

    @PostMapping("/task-boards/{boardId}/tasks")
    @Operation(summary = "Поставить сохраняемую задачу агента в очередь")
    public Mono<AgentTaskBoardApiDtos.Task> enqueueTask(
            @PathVariable UUID boardId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody AgentTaskRequest request
    ) {
        return Mono.defer(() -> {
            AgentTaskRequest routedRequest = routedTaskRequest(boardId, sessionId, request);
            return requireBoardAccess(boardId, sessionId)
                    .then(taskBoardService.enqueueTask(routedRequest))
                    .map(AgentTaskBoardApiDtos.Task::from);
        });
    }

    @PostMapping("/task-boards/{boardId}/claim")
    @Operation(summary = "Забрать следующую сохраняемую задачу агента из очереди")
    public Mono<AgentTaskBoardApiDtos.Claim> claimNextTask(
            @PathVariable UUID boardId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        return Mono.deferContextual(contextView -> isolationEnvelope(sessionId)
                .flatMap(isolation -> taskBoardService.claimNext(
                        boardId,
                        workerCommand.workerId(contextView),
                        workerCommand.leaseTtl(),
                        isolation
                )))
                .map(AgentTaskBoardApiDtos.Claim::from);
    }

    @PostMapping("/task-boards/{boardId}/dispatch/run-next")
    @Operation(summary = "Запустить следующую сохраняемую задачу через диспетчер агентского режима")
    public Mono<AgentTaskBoardApiDtos.Task> runNextTask(
            @PathVariable UUID boardId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        return Mono.deferContextual(contextView -> isolationEnvelope(sessionId)
                .flatMap(isolation -> taskDispatcher.runNext(
                        boardId,
                        workerCommand.workerId(contextView),
                        workerCommand.leaseTtl(),
                        isolation
                )))
                .map(AgentTaskBoardApiDtos.Task::from);
    }

    @PostMapping("/task-boards/{boardId}/reclaim")
    @Operation(summary = "Вернуть просроченные аренды сохраняемых задач и обновить снимок доски")
    public Mono<AgentTaskBoardApiDtos.Snapshot> reclaimStaleLeases(
            @PathVariable UUID boardId,
            @RequestParam(required = false) UUID sessionId
    ) {
        return requireBoardAccess(boardId, sessionId)
                .thenMany(taskBoardService.reclaimStaleLeases(null))
                .then(taskBoardSnapshot(boardId, sessionId));
    }

    @PostMapping("/task-boards/tasks/{taskId}/heartbeat")
    @Operation(summary = "Обновить пульс аренды сохраняемой задачи")
    public Mono<AgentTaskBoardApiDtos.Lease> heartbeatTask(
            @PathVariable UUID taskId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        return Mono.deferContextual(contextView -> requireTaskAccess(taskId, sessionId)
                .then(Mono.defer(() -> taskBoardService.heartbeat(
                        taskId, workerCommand.workerId(contextView), workerCommand.fencingToken(), workerCommand.leaseTtl()
                ))))
                .map(AgentTaskBoardApiDtos.Lease::from);
    }

    @PostMapping("/task-boards/tasks/{taskId}/running")
    @Operation(summary = "Отметить забранную сохраняемую задачу как выполняющуюся")
    public Mono<AgentTaskBoardApiDtos.Task> markTaskRunning(
            @PathVariable UUID taskId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        return Mono.deferContextual(contextView -> requireTaskAccess(taskId, sessionId)
                .then(Mono.defer(() -> taskBoardService.markRunning(
                        taskId, workerCommand.workerId(contextView), workerCommand.fencingToken()
                ))))
                .map(AgentTaskBoardApiDtos.Task::from);
    }

    @PostMapping("/task-boards/tasks/{taskId}/complete")
    @Operation(summary = "Завершить сохраняемую задачу и сохранить неизменяемый результат")
    public Mono<AgentTaskBoardApiDtos.Task> completeTask(
            @PathVariable UUID taskId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        return Mono.deferContextual(contextView -> requireTaskAccess(taskId, sessionId)
                .then(Mono.defer(() -> taskBoardService.complete(
                        taskId, workerCommand.workerId(contextView), workerCommand.fencingToken(),
                        workerCommand.resultPayload("Задача завершена через API управления.")
                ))))
                .map(AgentTaskBoardApiDtos.Task::from);
    }

    @PostMapping("/task-boards/tasks/{taskId}/fail")
    @Operation(summary = "Завершить долговременную задачу ошибкой и сохранить неизменяемую полезную нагрузку сбоя")
    public Mono<AgentTaskBoardApiDtos.Task> failTask(
            @PathVariable UUID taskId,
            @RequestParam(required = false) UUID sessionId,
            @RequestBody(required = false) AgentTaskBoardApiDtos.WorkerCommand command
    ) {
        AgentTaskBoardWorkerCommandInput workerCommand = AgentTaskBoardWorkerCommandInput.from(command);
        String reason = workerCommand.reasonOr("Задача завершена ошибкой через API управления.");
        return Mono.deferContextual(contextView -> requireTaskAccess(taskId, sessionId)
                .then(Mono.defer(() -> taskBoardService.fail(
                        taskId, workerCommand.workerId(contextView), workerCommand.fencingToken(),
                        reason, workerCommand.resultPayload(reason)
                ))))
                .map(AgentTaskBoardApiDtos.Task::from);
    }

    private Mono<com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard> requireBoardAccess(UUID boardId, UUID sessionId) {
        return isolationEnvelope(sessionId)
                .flatMap(isolation -> taskBoardService.requireBoardAccess(boardId, isolation));
    }

    private AgentTaskRequest routedTaskRequest(UUID boardId, UUID sessionId, AgentTaskRequest request) {
        try {
            return AgentTaskBoardEnqueueRequest
                    .fromPath(boardId, sessionId, request)
                    .toTaskRequest();
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task request is invalid", error);
        }
    }

    private Mono<AgentTask> requireTaskAccess(UUID taskId, UUID sessionId) {
        return taskBoardService.getTask(taskId)
                .flatMap(task -> requireBoardAccess(task.getBoardId(), sessionId).thenReturn(task));
    }

}
