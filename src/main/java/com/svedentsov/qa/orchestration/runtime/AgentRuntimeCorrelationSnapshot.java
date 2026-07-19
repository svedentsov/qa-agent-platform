package com.svedentsov.qa.orchestration.runtime;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Explicit persisted serialization boundary for approval/recovery correlation rehydration.
 */
public record AgentRuntimeCorrelationSnapshot(
    UUID sessionId,
    UUID branchId,
    UUID turnId,
    UUID taskId,
    UUID runId,
    UUID executionId,
    UUID workspaceId,
    UUID toolCallId
) {

    public static AgentRuntimeCorrelationSnapshot from(AgentRuntimeCorrelationIds ids) {
        AgentRuntimeCorrelationIds required = Objects.requireNonNull(ids, "ids");
        return new AgentRuntimeCorrelationSnapshot(
            required.sessionId(),
            required.branchId(),
            required.turnId(),
            required.taskId(),
            required.runId(),
            required.executionId(),
            required.workspaceId(),
            required.toolCallId()
        );
    }

    public static AgentRuntimeCorrelationSnapshot fromPersistedMap(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return new AgentRuntimeCorrelationSnapshot(
            requiredUuid(values, "sessionId"),
            requiredUuid(values, "branchId"),
            requiredUuid(values, "turnId"),
            requiredUuid(values, "taskId"),
            requiredUuid(values, "runId"),
            optionalUuid(values, "executionId"),
            optionalUuid(values, "workspaceId"),
            optionalUuid(values, "toolCallId")
        );
    }

    public AgentRuntimeCorrelationIds toCorrelationIds() {
        AgentRuntimeCorrelationIds ids = AgentRuntimeCorrelationIds.forAcceptedTurn(
            new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(sessionId),
                new AgentRuntimeCorrelationIds.BranchId(branchId),
                new AgentRuntimeCorrelationIds.TurnId(turnId)
            ),
            new AgentRuntimeCorrelationIds.TaskId(taskId),
            new AgentRuntimeCorrelationIds.RunId(runId),
            executionId == null ? null : new AgentRuntimeCorrelationIds.ExecutionId(executionId),
            workspaceId == null ? null : new AgentRuntimeCorrelationIds.WorkspaceId(workspaceId)
        );
        return toolCallId == null
            ? ids
            : ids.withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(toolCallId));
    }

    public Map<String, Object> toMap() {
        return toCorrelationIds().toTraceMap();
    }

    private static UUID requiredUuid(Map<String, Object> values, String key) {
        UUID value = optionalUuid(values, key);
        if (value == null) {
            throw new IllegalArgumentException("Persisted runtime correlation requires " + key);
        }
        return value;
    }

    private static UUID optionalUuid(Map<String, Object> values, String key) {
        Object raw = values.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof UUID uuid) {
            return uuid;
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return UUID.fromString(text.trim());
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Persisted runtime correlation field " + key + " must be UUID", error);
            }
        }
        throw new IllegalArgumentException("Persisted runtime correlation field " + key + " must be UUID");
    }
}
