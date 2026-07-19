package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTask;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskClaim;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskLease;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskStatus;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DTO HTTP API для досок задач агентской среды.
 *
 * <p>Класс изолирует модели хранения доски задач от JSON-контракта интерфейса: наружу уходят только
 * стабильные поля доски, задачи, временной блокировки, захвата и команды исполнителя без внутренних R2DBC-сущностей.</p>
 */
public final class AgentTaskBoardApiDtos {

    private AgentTaskBoardApiDtos() {
    }

    /**
     * Хранит компактный набор данных Board, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Board(
            UUID id,
            String name,
            String tenantId,
            UUID projectId,
            String workspaceId,
            UUID sessionId,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static Board from(AgentTaskBoard board) {
            return new Board(
                    board.getId(),
                    board.getName(),
                    board.getTenantId(),
                    board.getProjectId(),
                    board.getWorkspaceId(),
                    board.getSessionId(),
                    board.getCreatedAt(),
                    board.getUpdatedAt()
            );
        }
    }

    /**
     * Хранит компактный набор данных Task, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Task(
            UUID id,
            UUID boardId,
            UUID parentTaskId,
            AgentTaskStatus status,
            String assignedAgent,
            String capabilityProfile,
            String inputPayload,
            String resultPayload,
            Integer failureCount,
            Long claimVersion,
            String blockedReason,
            String traceId,
            Instant createdAt,
            Instant updatedAt
    ) {
        public Task(
                UUID id, UUID boardId, UUID parentTaskId, AgentTaskStatus status,
                String assignedAgent, String capabilityProfile, String inputPayload,
                String resultPayload, Integer failureCount, String blockedReason,
                String traceId, Instant createdAt, Instant updatedAt
        ) {
            this(id, boardId, parentTaskId, status, assignedAgent, capabilityProfile, inputPayload,
                    resultPayload, failureCount, null, blockedReason, traceId, createdAt, updatedAt);
        }

        public static Task from(AgentTask task) {
            return new Task(
                    task.getId(),
                    task.getBoardId(),
                    task.getParentTaskId(),
                    task.getStatus(),
                    task.getAssignedAgent(),
                    task.getCapabilityProfile(),
                    redact(task.getInputPayload()),
                    redact(task.getResultPayload()),
                    task.getFailureCount(),
                    task.getClaimVersion(),
                    redact(task.getBlockedReason()),
                    task.getTraceId(),
                    task.getCreatedAt(),
                    task.getUpdatedAt()
            );
        }

        private static String redact(String value) {
            return AgentRuntimeRedactor.redactText(value);
        }
    }

    /**
     * Хранит компактный набор данных Lease, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Lease(
            UUID taskId,
            String workerId,
            Instant claimedAt,
            Instant heartbeatAt,
            Instant expiresAt,
            Long fencingToken
    ) {
        public Lease(UUID taskId, String workerId, Instant claimedAt, Instant heartbeatAt, Instant expiresAt) {
            this(taskId, workerId, claimedAt, heartbeatAt, expiresAt, null);
        }

        public static Lease from(AgentTaskLease lease) {
            return new Lease(
                    lease.getTaskId(),
                    AgentRuntimeRedactor.redactText(lease.getWorkerId()),
                    lease.getClaimedAt(),
                    lease.getHeartbeatAt(),
                    lease.getExpiresAt(),
                    lease.getFencingToken()
            );
        }
    }

    /**
     * Хранит компактный набор данных Claim, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Claim(Task task, Lease lease) {
        public static Claim from(AgentTaskClaim claim) {
            return new Claim(Task.from(claim.task()), Lease.from(claim.lease()));
        }
    }

    /**
     * Хранит компактный набор данных Worker Command, передаваемый внутри контура HTTP API agent runtime.
     */
    public record WorkerCommand(
            String workerId,
            Long leaseTtlSeconds,
            String reason,
            Map<String, Object> result,
            Long fencingToken
    ) {
        public WorkerCommand {
            result = AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }

        public WorkerCommand(String workerId, Long leaseTtlSeconds, String reason, Map<String, Object> result) {
            this(workerId, leaseTtlSeconds, reason, result, null);
        }
    }

    /**
     * Хранит компактный набор данных Snapshot, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Snapshot(
            Board board,
            List<Task> tasks,
            List<Lease> leases,
            Map<AgentTaskStatus, Long> counts,
            Instant generatedAt
    ) {
        public Snapshot {
            tasks = List.copyOf(tasks == null ? List.of() : tasks);
            leases = List.copyOf(leases == null ? List.of() : leases);
            counts = immutableCounts(counts);
        }

        public static Snapshot from(AgentTaskBoard board, List<AgentTask> tasks, List<AgentTaskLease> leases) {
            Map<AgentTaskStatus, Long> counts = tasks.stream()
                    .collect(Collectors.groupingBy(AgentTask::getStatus, Collectors.counting()));
            return new Snapshot(
                    Board.from(board),
                    tasks.stream().map(Task::from).toList(),
                    leases.stream().map(Lease::from).toList(),
                    counts,
                    Instant.now()
            );
        }

        private static Map<AgentTaskStatus, Long> immutableCounts(Map<AgentTaskStatus, Long> counts) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(counts == null ? Map.of() : counts));
        }
    }
}
