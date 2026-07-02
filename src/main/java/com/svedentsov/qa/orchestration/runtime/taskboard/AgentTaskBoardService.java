package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;

/**
 * Управляет сохраняемыми сущностями доски задач агентского режима: досками, задачами, блокировками исполнителей
 * и статусами повторного выполнения.
 *
 * <p>Сервис является границей хранения для интерфейса доски задач и диспетчера: он проверяет область изоляции,
 * выдает задачи по протоколу временной блокировки и не запускает саму агентскую среду.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentTaskBoardService {

    private static final int FAILURE_LIMIT = 3;

    private final AgentTaskBoardRepository boardRepository;
    private final AgentTaskRepository taskRepository;
    private final AgentTaskLeaseRepository leaseRepository;
    private final DatabaseClient databaseClient;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;

    public Mono<AgentTaskBoard> createBoard(AgentTaskBoardRequest request) {
        Instant now = Instant.now();
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(UUID.randomUUID());
        board.setName(AgentTaskBoardDefaults.boardName(request));
        board.setTenantId(request == null ? null : request.tenantId());
        board.setProjectId(request == null ? null : request.projectId());
        board.setWorkspaceId(request == null ? null : request.workspaceId());
        board.setSessionId(request == null ? null : request.sessionId());
        board.setCreatedAt(now);
        board.setUpdatedAt(now);
        return entityTemplate.insert(AgentTaskBoard.class).using(board);
    }

    public Flux<AgentTaskBoard> listBoards(String tenantId, UUID projectId) {
        if (hasText(tenantId) && projectId != null) {
            return boardRepository.findByTenantIdAndProjectIdOrderByCreatedAtDesc(tenantId.trim(), projectId);
        }
        return boardRepository.findAll()
                .sort(Comparator.comparing(
                        AgentTaskBoard::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ));
    }

    public Mono<AgentTaskBoard> getBoard(UUID boardId) {
        if (boardId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        return boardRepository.findById(boardId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Доска задач не найдена: " + boardId)));
    }

    public Flux<AgentTask> listTasks(UUID boardId) {
        if (boardId == null) {
            return Flux.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        return taskRepository.findByBoardIdOrderByCreatedAtAsc(boardId);
    }

    public Mono<AgentTask> getTask(UUID taskId) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID задачи"));
        }
        return taskRepository.findById(taskId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Задача не найдена: " + taskId)));
    }

    public Flux<AgentTaskLease> listLeases(UUID boardId) {
        return listTasks(boardId)
                .flatMap(task -> leaseRepository.findById(task.getId()));
    }

    public Mono<AgentTask> enqueueTask(AgentTaskRequest request) {
        if (request == null || request.boardId() == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        Instant now = Instant.now();
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(request.boardId());
        task.setParentTaskId(request.parentTaskId());
        task.setStatus(AgentTaskStatus.QUEUED);
        task.setAssignedAgent(AgentTaskBoardDefaults.trimToNull(request.assignedAgent()));
        CapabilityProfile profile = request.capabilityProfile() == null ? CapabilityProfile.AGENT : request.capabilityProfile();
        task.setCapabilityProfile(profile.name());
        task.setInputPayload(toJson(AgentTaskInputPayload.fromApi(request.input()).values()));
        task.setFailureCount(0);
        task.setTraceId(AgentTaskBoardDefaults.trimToNull(request.traceId()));
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        return entityTemplate.insert(AgentTask.class).using(task);
    }

    public Mono<AgentTaskClaim> claimNext(UUID boardId, String workerId, Duration leaseTtl) {
        if (boardId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        return taskRepository.findFirstByBoardIdAndStatusOrderByCreatedAtAsc(boardId, AgentTaskStatus.QUEUED.name())
                .flatMap(task -> claimTask(task, workerId, leaseTtl));
    }

    public Mono<AgentTaskClaim> claimNext(
            UUID boardId,
            String workerId,
            Duration leaseTtl,
            AgentRuntimeIsolationEnvelope isolationEnvelope
    ) {
        return requireBoardAccess(boardId, isolationEnvelope)
                .then(claimNext(boardId, workerId, leaseTtl));
    }

    public Mono<AgentTaskBoard> requireBoardAccess(UUID boardId, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        if (boardId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        if (isolationEnvelope == null) {
            return Mono.error(new AccessDeniedException("Для доступа к доске задач нужен изоляционный контур."));
        }
        return boardRepository.findById(boardId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Доска задач не найдена: " + boardId)))
                .flatMap(board -> hasBoardAccess(board, isolationEnvelope)
                        ? Mono.just(board)
                        : Mono.error(new AccessDeniedException("Доска задач находится вне текущего изоляционного контура агентского режима.")));
    }

    public Mono<AgentTaskClaim> claimTask(AgentTask task, String workerId, Duration leaseTtl) {
        if (task == null || task.getId() == null) {
            return Mono.empty();
        }
        String effectiveWorkerId = AgentTaskBoardDefaults.workerId(workerId);
        Instant now = Instant.now();
        Duration effectiveTtl = leaseTtl == null || leaseTtl.isNegative() || leaseTtl.isZero()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        return updateStatus(task.getId(), AgentTaskStatus.QUEUED, AgentTaskStatus.CLAIMED, now)
                .filter(updated -> updated)
                .flatMap(ignored -> {
                    AgentTaskLease lease = new AgentTaskLease();
                    lease.setTaskId(task.getId());
                    lease.setWorkerId(effectiveWorkerId);
                    lease.setClaimedAt(now);
                    lease.setHeartbeatAt(now);
                    lease.setExpiresAt(now.plus(effectiveTtl));
                    task.setStatus(AgentTaskStatus.CLAIMED);
                    task.setUpdatedAt(now);
                    return entityTemplate.insert(AgentTaskLease.class)
                            .using(lease)
                            .map(savedLease -> new AgentTaskClaim(task, savedLease));
                });
    }

    public Mono<AgentTaskLease> heartbeat(UUID taskId, String workerId, Duration leaseTtl) {
        Instant now = Instant.now();
        Duration effectiveTtl = leaseTtl == null || leaseTtl.isNegative() || leaseTtl.isZero()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        return leaseForWorker(taskId, workerId)
                .flatMap(lease -> {
                    lease.setHeartbeatAt(now);
                    lease.setExpiresAt(now.plus(effectiveTtl));
                    return leaseRepository.save(lease);
                });
    }

    public Mono<AgentTask> markRunning(UUID taskId, String workerId) {
        return leaseForWorker(taskId, workerId)
                .then(taskRepository.findById(taskId))
                .flatMap(task -> {
                    task.setStatus(AgentTaskStatus.RUNNING);
                    task.setUpdatedAt(Instant.now());
                    return taskRepository.save(task);
                });
    }

    public Mono<AgentTask> complete(UUID taskId, String workerId, Map<String, Object> result) {
        return leaseForWorker(taskId, workerId)
                .then(taskRepository.findById(taskId))
                .flatMap(task -> {
                    task.setStatus(AgentTaskStatus.SUCCEEDED);
                    task.setResultPayload(toRedactedJson(result));
                    task.setUpdatedAt(Instant.now());
                    return taskRepository.save(task);
                })
                .delayUntil(saved -> leaseRepository.deleteById(taskId));
    }

    public Mono<AgentTask> fail(UUID taskId, String workerId, String reason, Map<String, Object> result) {
        return leaseForWorker(taskId, workerId)
                .then(taskRepository.findById(taskId))
                .flatMap(task -> {
                    int failures = task.getFailureCount() == null ? 1 : task.getFailureCount() + 1;
                    boolean blocked = failures >= FAILURE_LIMIT;
                    task.setFailureCount(failures);
                    task.setStatus(blocked ? AgentTaskStatus.BLOCKED : AgentTaskStatus.QUEUED);
                    task.setBlockedReason(blocked ? AgentRuntimeRedactor.redactText(AgentTaskBoardDefaults.blockedReason(reason)) : null);
                    task.setResultPayload(toRedactedJson(AgentTaskBoardDefaults.failureResult(result, reason)));
                    task.setUpdatedAt(Instant.now());
                    return taskRepository.save(task);
                })
                .delayUntil(saved -> leaseRepository.deleteById(taskId));
    }

    public Flux<AgentTask> reclaimStaleLeases(Instant now) {
        Instant effectiveNow = now == null ? Instant.now() : now;
        return leaseRepository.findByExpiresAtBefore(effectiveNow)
                .flatMap(lease -> taskRepository.findById(lease.getTaskId())
                        .flatMap(task -> {
                            task.setStatus(AgentTaskStatus.QUEUED);
                            task.setUpdatedAt(effectiveNow);
                            return taskRepository.save(task);
                        })
                        .delayUntil(task -> leaseRepository.deleteById(lease.getTaskId())));
    }

    private Mono<Boolean> updateStatus(UUID taskId, AgentTaskStatus expected, AgentTaskStatus next, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks
                        SET status = :nextStatus, updated_at = :updatedAt
                        WHERE id = :taskId AND status = :expectedStatus
                        """)
                .bind("nextStatus", next.name())
                .bind("updatedAt", now)
                .bind("taskId", taskId)
                .bind("expectedStatus", expected.name())
                .fetch()
                .rowsUpdated()
                .map(rows -> rows > 0);
    }

    private boolean hasBoardAccess(AgentTaskBoard board, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        if (board == null || isolationEnvelope == null) {
            return false;
        }
        return tenantAllowed(board, isolationEnvelope)
                && projectAllowed(board, isolationEnvelope)
                && sessionAllowed(board, isolationEnvelope);
    }

    private boolean tenantAllowed(AgentTaskBoard board, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        if (!hasText(board.getTenantId())) {
            return true;
        }
        String tenantId = board.getTenantId().trim();
        return tenantId.equals(isolationEnvelope.tenantId())
                || isolationEnvelope.authorizedTenantIds().contains(tenantId);
    }

    private boolean projectAllowed(AgentTaskBoard board, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        if (board.getProjectId() == null) {
            return true;
        }
        String projectId = board.getProjectId().toString();
        return projectId.equals(isolationEnvelope.projectId())
                || isolationEnvelope.authorizedProjectIds().contains(projectId);
    }

    private boolean sessionAllowed(AgentTaskBoard board, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        return board.getSessionId() == null
                || board.getSessionId().equals(isolationEnvelope.sessionId());
    }

    private Mono<AgentTaskLease> leaseForWorker(UUID taskId, String workerId) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID задачи"));
        }
        String effectiveWorkerId = AgentTaskBoardDefaults.workerId(workerId);
        return leaseRepository.findById(taskId)
                .switchIfEmpty(Mono.error(new IllegalStateException("Аренда задачи отсутствует.")))
                .flatMap(lease -> effectiveWorkerId.equals(lease.getWorkerId())
                        ? Mono.just(lease)
                        : Mono.error(new IllegalStateException("Аренда задачи принадлежит другому воркеру.")));
    }

    private String toJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать полезную нагрузку задачи", error);
        }
    }

    private String toRedactedJson(Map<String, Object> value) {
        return toJson(AgentTaskResultPayload.fromWorker(value).redactedValues());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
