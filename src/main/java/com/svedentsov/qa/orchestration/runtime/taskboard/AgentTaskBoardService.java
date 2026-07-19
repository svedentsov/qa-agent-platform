package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueMetrics;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOperation;
import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueOutcome;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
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

    private OrchestrationTelemetry telemetry = OrchestrationTelemetry.noop();
    private DurableQueueMetrics durableQueueMetrics;

    @Autowired(required = false)
    void configureTelemetry(OrchestrationTelemetry telemetry) {
        this.telemetry = telemetry == null ? OrchestrationTelemetry.noop() : telemetry;
    }

    @Autowired(required = false)
    void configureDurableQueueMetrics(DurableQueueMetrics durableQueueMetrics) {
        this.durableQueueMetrics = durableQueueMetrics;
    }

    private static final int FAILURE_LIMIT = 3;

    private final AgentTaskBoardRepository boardRepository;
    private final AgentTaskRepository taskRepository;
    private final AgentTaskLeaseRepository leaseRepository;
    private final DatabaseClient databaseClient;
    private final R2dbcEntityTemplate entityTemplate;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public Mono<AgentTaskBoard> createBoard(AgentTaskBoardRequest request) {
        Instant now = timeSource.now();
        AgentTaskBoard board = new AgentTaskBoard();
        board.setId(idSource.next("task-board"));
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
        Instant now = timeSource.now();
        AgentTask task = new AgentTask();
        task.setId(idSource.next("task"));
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

    @Transactional
    public Mono<AgentTaskClaim> claimNext(UUID boardId, String workerId, Duration leaseTtl) {
        long startedNanos = System.nanoTime();
        Mono<AgentTaskClaim> claim = claimNextInternal(boardId, workerId, leaseTtl)
                .doOnNext(ignored -> recordClaim(DurableQueueOutcome.SUCCEEDED, startedNanos))
                .doOnError(ignored -> recordClaim(DurableQueueOutcome.FAILED, startedNanos))
                .switchIfEmpty(Mono.defer(() -> {
                    recordClaim(DurableQueueOutcome.EMPTY, startedNanos);
                    return Mono.empty();
                }));
        return telemetry.observeMono(
                OrchestrationTelemetry.Operation.TASK_CLAIM,
                boardId == null ? null : boardId.toString(),
                claim
        );
    }

    private Mono<AgentTaskClaim> claimNextInternal(UUID boardId, String workerId, Duration leaseTtl) {
        if (boardId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID доски"));
        }
        return taskRepository.findFirstByBoardIdAndStatusOrderByCreatedAtAsc(boardId, AgentTaskStatus.QUEUED.name())
                .flatMap(task -> claimTask(task, workerId, leaseTtl));
    }

    @Transactional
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

    @Transactional
    public Mono<AgentTaskClaim> claimTask(AgentTask task, String workerId, Duration leaseTtl) {
        if (task == null || task.getId() == null) {
            return Mono.empty();
        }
        String effectiveWorkerId = AgentTaskBoardDefaults.workerId(workerId);
        Instant now = timeSource.now();
        Duration effectiveTtl = leaseTtl == null || leaseTtl.isNegative() || leaseTtl.isZero()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        return claimStatus(task.getId(), now)
                .flatMap(claimed -> {
                    AgentTaskLease lease = new AgentTaskLease();
                    lease.setTaskId(task.getId());
                    lease.setWorkerId(effectiveWorkerId);
                    lease.setClaimedAt(now);
                    lease.setHeartbeatAt(now);
                    lease.setExpiresAt(now.plus(effectiveTtl));
                    lease.setFencingToken(claimed.getClaimVersion());
                    return entityTemplate.insert(AgentTaskLease.class)
                            .using(lease)
                            .map(savedLease -> new AgentTaskClaim(claimed, savedLease));
                });
    }

    Mono<AgentTaskLease> heartbeat(UUID taskId, String workerId, Duration leaseTtl) {
        return heartbeat(taskId, workerId, null, leaseTtl);
    }

    public Mono<AgentTaskLease> heartbeat(UUID taskId, String workerId, Long fencingToken, Duration leaseTtl) {
        Instant now = timeSource.now();
        Duration effectiveTtl = leaseTtl == null || leaseTtl.isNegative() || leaseTtl.isZero()
                ? Duration.ofMinutes(5)
                : leaseTtl;
        return leaseForWorker(taskId, workerId, fencingToken, now)
                .flatMap(lease -> databaseClient.sql("""
                                UPDATE agent_runtime_task_leases
                                SET heartbeat_at = :heartbeatAt, expires_at = :expiresAt
                                WHERE task_id = :taskId AND worker_id = :workerId
                                  AND fencing_token = :fencingToken AND expires_at > :now
                                  AND EXISTS (
                                    SELECT 1 FROM agent_runtime_tasks task
                                    WHERE task.id = :taskId AND task.claim_version = :fencingToken
                                      AND task.status IN ('CLAIMED', 'RUNNING')
                                  )
                                """)
                        .bind("heartbeatAt", now)
                        .bind("expiresAt", now.plus(effectiveTtl))
                        .bind("taskId", taskId)
                        .bind("workerId", lease.getWorkerId())
                        .bind("fencingToken", lease.getFencingToken())
                        .bind("now", now)
                        .fetch().rowsUpdated()
                        .filter(rows -> rows == 1)
                        .switchIfEmpty(staleLease())
                        .then(leaseRepository.findById(taskId)));
    }

    Mono<AgentTask> markRunning(UUID taskId, String workerId) {
        return markRunning(taskId, workerId, null);
    }

    public Mono<AgentTask> markRunning(UUID taskId, String workerId, Long fencingToken) {
        Instant now = timeSource.now();
        return leaseForWorker(taskId, workerId, fencingToken, now)
                .flatMap(lease -> fencedStatusUpdate(taskId, lease, now, AgentTaskStatus.RUNNING));
    }

    Mono<AgentTask> complete(UUID taskId, String workerId, Map<String, Object> result) {
        return complete(taskId, workerId, null, result);
    }

    @Transactional
    public Mono<AgentTask> complete(UUID taskId, String workerId, Long fencingToken, Map<String, Object> result) {
        Instant now = timeSource.now();
        return leaseForWorker(taskId, workerId, fencingToken, now)
                .flatMap(lease -> fencedComplete(taskId, lease, now, toRedactedJson(result)))
                .delayUntil(saved -> leaseRepository.deleteById(taskId));
    }

    Mono<AgentTask> fail(UUID taskId, String workerId, String reason, Map<String, Object> result) {
        return fail(taskId, workerId, null, reason, result);
    }

    @Transactional
    public Mono<AgentTask> fail(UUID taskId, String workerId, Long fencingToken, String reason, Map<String, Object> result) {
        Instant now = timeSource.now();
        String safeReason = AgentRuntimeRedactor.redactText(AgentTaskBoardDefaults.blockedReason(reason));
        String payload = toRedactedJson(AgentTaskBoardDefaults.failureResult(result, reason));
        return leaseForWorker(taskId, workerId, fencingToken, now)
                .flatMap(lease -> fencedFailure(taskId, lease, now, safeReason, payload))
                .delayUntil(saved -> leaseRepository.deleteById(taskId));
    }

    @Transactional
    public Flux<AgentTask> reclaimStaleLeases(Instant now) {
        Instant effectiveNow = now == null ? timeSource.now() : now;
        return leaseRepository.findByExpiresAtBefore(effectiveNow)
                .concatMap(lease -> reclaimLease(lease, effectiveNow));
    }

    private Mono<AgentTask> claimStatus(UUID taskId, Instant now) {
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks
                        SET status = 'CLAIMED', claim_version = claim_version + 1, updated_at = :updatedAt
                        WHERE id = :taskId AND status = 'QUEUED'
                        """)
                .bind("updatedAt", now)
                .bind("taskId", taskId)
                .fetch()
                .rowsUpdated()
                .flatMap(rows -> rows == 1 ? taskRepository.findById(taskId) : Mono.empty());
    }

    private boolean hasBoardAccess(AgentTaskBoard board, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        if (board == null || isolationEnvelope == null) {
            return false;
        }
        if (!hasText(board.getTenantId()) && board.getProjectId() == null && board.getSessionId() == null) {
            return hasGlobalBoardAuthority(isolationEnvelope);
        }
        return tenantAllowed(board, isolationEnvelope)
                && projectAllowed(board, isolationEnvelope)
                && sessionAllowed(board, isolationEnvelope);
    }

    private boolean hasGlobalBoardAuthority(AgentRuntimeIsolationEnvelope isolationEnvelope) {
        return isolationEnvelope.permissions().stream().anyMatch("ORCHESTRATION_ADMIN"::equalsIgnoreCase)
                || isolationEnvelope.roles().stream().anyMatch(role ->
                "ROLE_ADMIN".equalsIgnoreCase(role) || "ROLE_AGENTOPS_ADMIN".equalsIgnoreCase(role));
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

    private Mono<AgentTask> fencedStatusUpdate(
            UUID taskId, AgentTaskLease lease, Instant now, AgentTaskStatus next
    ) {
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks task
                        SET status = :nextStatus, updated_at = :updatedAt
                        WHERE task.id = :taskId AND task.status = 'CLAIMED'
                          AND task.claim_version = :fencingToken
                          AND EXISTS (
                            SELECT 1 FROM agent_runtime_task_leases lease
                            WHERE lease.task_id = task.id AND lease.worker_id = :workerId
                              AND lease.fencing_token = :fencingToken AND lease.expires_at > :now
                          )
                        """)
                .bind("nextStatus", next.name()).bind("updatedAt", now).bind("taskId", taskId)
                .bind("workerId", lease.getWorkerId()).bind("fencingToken", lease.getFencingToken()).bind("now", now)
                .fetch().rowsUpdated().filter(rows -> rows == 1).switchIfEmpty(staleLease())
                .then(taskRepository.findById(taskId));
    }

    private Mono<AgentTask> fencedComplete(
            UUID taskId, AgentTaskLease lease, Instant now, String resultPayload
    ) {
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks task
                        SET status = 'SUCCEEDED', result_payload = :resultPayload, updated_at = :updatedAt
                        WHERE task.id = :taskId AND task.status IN ('CLAIMED', 'RUNNING')
                          AND task.claim_version = :fencingToken
                          AND EXISTS (
                            SELECT 1 FROM agent_runtime_task_leases lease
                            WHERE lease.task_id = task.id AND lease.worker_id = :workerId
                              AND lease.fencing_token = :fencingToken AND lease.expires_at > :now
                          )
                        """)
                .bind("resultPayload", resultPayload).bind("updatedAt", now).bind("taskId", taskId)
                .bind("workerId", lease.getWorkerId()).bind("fencingToken", lease.getFencingToken()).bind("now", now)
                .fetch().rowsUpdated().filter(rows -> rows == 1).switchIfEmpty(staleLease())
                .then(taskRepository.findById(taskId));
    }

    private Mono<AgentTask> fencedFailure(
            UUID taskId, AgentTaskLease lease, Instant now, String blockedReason, String resultPayload
    ) {
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks task
                        SET failure_count = failure_count + 1,
                            status = CASE WHEN failure_count + 1 >= :failureLimit THEN 'BLOCKED' ELSE 'QUEUED' END,
                            blocked_reason = CASE WHEN failure_count + 1 >= :failureLimit THEN :blockedReason ELSE NULL END,
                            result_payload = :resultPayload, updated_at = :updatedAt
                        WHERE task.id = :taskId AND task.status IN ('CLAIMED', 'RUNNING')
                          AND task.claim_version = :fencingToken
                          AND EXISTS (
                            SELECT 1 FROM agent_runtime_task_leases lease
                            WHERE lease.task_id = task.id AND lease.worker_id = :workerId
                              AND lease.fencing_token = :fencingToken AND lease.expires_at > :now
                          )
                        """)
                .bind("failureLimit", FAILURE_LIMIT).bind("blockedReason", blockedReason)
                .bind("resultPayload", resultPayload).bind("updatedAt", now).bind("taskId", taskId)
                .bind("workerId", lease.getWorkerId()).bind("fencingToken", lease.getFencingToken()).bind("now", now)
                .fetch().rowsUpdated().filter(rows -> rows == 1).switchIfEmpty(staleLease())
                .then(taskRepository.findById(taskId));
    }

    private Mono<AgentTask> reclaimLease(AgentTaskLease lease, Instant now) {
        if (lease == null || lease.getTaskId() == null || lease.getFencingToken() == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        UPDATE agent_runtime_tasks
                        SET status = 'QUEUED', updated_at = :updatedAt
                        WHERE id = :taskId AND status IN ('CLAIMED', 'RUNNING')
                          AND claim_version = :fencingToken
                        """)
                .bind("updatedAt", now).bind("taskId", lease.getTaskId())
                .bind("fencingToken", lease.getFencingToken()).fetch().rowsUpdated()
                .flatMap(rows -> leaseRepository.deleteById(lease.getTaskId())
                        .then(rows == 1 ? taskRepository.findById(lease.getTaskId()) : Mono.empty()));
    }

    private Mono<AgentTaskLease> leaseForWorker(UUID taskId, String workerId, Long fencingToken, Instant now) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID задачи"));
        }
        String effectiveWorkerId = AgentTaskBoardDefaults.workerId(workerId);
        return leaseRepository.findById(taskId)
                .switchIfEmpty(Mono.error(new IllegalStateException("Аренда задачи отсутствует.")))
                .flatMap(lease -> {
                    if (!effectiveWorkerId.equals(lease.getWorkerId())) {
                        return Mono.error(new IllegalStateException("Аренда задачи принадлежит другому воркеру."));
                    }
                    if (lease.getFencingToken() == null
                            || fencingToken != null && !fencingToken.equals(lease.getFencingToken())
                            || lease.getExpiresAt() == null || !lease.getExpiresAt().isAfter(now)) {
                        return staleLease();
                    }
                    return Mono.just(lease);
                });
    }

    private <T> Mono<T> staleLease() {
        return Mono.error(new IllegalStateException("Аренда задачи просрочена или fencing token устарел."));
    }

    private void recordClaim(DurableQueueOutcome outcome, long startedNanos) {
        if (durableQueueMetrics != null) {
            durableQueueMetrics.recordOperation(
                    DurableQueueName.TASKBOARD,
                    DurableQueueOperation.CLAIM,
                    outcome,
                    Duration.ofNanos(Math.max(0L, System.nanoTime() - startedNanos)));
        }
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
