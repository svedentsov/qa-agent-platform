package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.assistant.contract.AssistantCorrelationContext;

import java.nio.ByteBuffer;
import java.util.*;

/**
 * Immutable, strongly typed correlation envelope for one accepted agent-runtime turn.
 */
public final class AgentRuntimeCorrelationIds implements AssistantCorrelationContext {

    public static final String CONTEXT_KEY = AssistantCorrelationContext.CONTEXT_KEY;
    private static final UUID NIL_UUID = new UUID(0L, 0L);
    private static final UUID DEFAULT_BRANCH_NAMESPACE = new UUID(
        0x52a7d4c61e2b4f31L,
        0x9b58a40f6d8372c5L
    );
    private static final Set<String> RESERVED_TRACE_KEYS = Set.of(
        "sessionId",
        "branchId",
        "turnId",
        "taskId",
        "runId",
        "executionId",
        "workspaceId",
        "toolCallId"
    );

    private final SessionId session;
    private final BranchId branch;
    private final TurnId turn;
    private final TaskId task;
    private final RunId run;
    private final ExecutionId execution;
    private final WorkspaceId workspace;
    private final ToolCallId toolCall;

    private AgentRuntimeCorrelationIds(
        AcceptedTurnCoordinates acceptedTurn,
        TaskId task,
        RunId run,
        ExecutionId execution,
        WorkspaceId workspace,
        ToolCallId toolCall
    ) {
        AcceptedTurnCoordinates accepted = Objects.requireNonNull(acceptedTurn, "acceptedTurn");
        this.session = accepted.sessionId();
        this.branch = accepted.branchId();
        this.turn = accepted.turnId();
        this.task = Objects.requireNonNull(task, "task");
        this.run = Objects.requireNonNull(run, "run");
        this.execution = execution;
        this.workspace = workspace;
        this.toolCall = toolCall;
        validateNoConflation(
            session.value(),
            branch.value(),
            turn.value(),
            task.value(),
            run.value(),
            value(execution),
            value(workspace),
            value(toolCall)
        );
    }

    public static AgentRuntimeCorrelationIds forAcceptedTurn(
        AcceptedTurnCoordinates acceptedTurn,
        TaskId taskId,
        RunId runId,
        ExecutionId executionId,
        WorkspaceId workspaceId
    ) {
        return new AgentRuntimeCorrelationIds(
            acceptedTurn,
            taskId,
            runId,
            executionId,
            workspaceId,
            null
        );
    }

    /**
     * Produces the stable default branch for a server-owned session while no separately persisted
     * branch entity exists. Turn ids, query text and serialized fields are intentionally not inputs.
     */
    public static UUID defaultBranchIdForSession(UUID sessionId) {
        UUID session = requireUuid(sessionId, "sessionId");
        ByteBuffer coordinates = ByteBuffer.allocate(Long.BYTES * 4);
        coordinates.putLong(DEFAULT_BRANCH_NAMESPACE.getMostSignificantBits());
        coordinates.putLong(DEFAULT_BRANCH_NAMESPACE.getLeastSignificantBits());
        coordinates.putLong(session.getMostSignificantBits());
        coordinates.putLong(session.getLeastSignificantBits());
        return UUID.nameUUIDFromBytes(coordinates.array());
    }

    /**
     * Reads only the typed envelope. Serialized maps and strings are never reconstructed.
     */
    public static AgentRuntimeCorrelationIds from(AgentContext context) {
        if (context == null || context.payload() == null) {
            return null;
        }
        Object value = context.payload().get(CONTEXT_KEY);
        return value instanceof AgentRuntimeCorrelationIds ids ? ids : null;
    }

    public AgentRuntimeCorrelationIds withToolCallId(ToolCallId nextToolCallId) {
        return new AgentRuntimeCorrelationIds(
            acceptedTurn(),
            task,
            run,
            execution,
            workspace,
            Objects.requireNonNull(nextToolCallId, "nextToolCallId")
        );
    }

    public AgentRuntimeCorrelationIds withNewToolCallId() {
        ToolCallId nextToolCallId;
        do {
            nextToolCallId = new ToolCallId(UUID.randomUUID());
        } while (usesCoordinate(nextToolCallId.value()));
        return withToolCallId(nextToolCallId);
    }

    public AgentRuntimeCorrelationIds withExecutionId(ExecutionId nextExecutionId) {
        return new AgentRuntimeCorrelationIds(
            acceptedTurn(),
            task,
            run,
            Objects.requireNonNull(nextExecutionId, "nextExecutionId"),
            workspace,
            null
        );
    }

    public AgentRuntimeCorrelationIds withoutToolCallId() {
        if (toolCall == null) {
            return this;
        }
        return new AgentRuntimeCorrelationIds(acceptedTurn(), task, run, execution, workspace, null);
    }

    public UUID sessionId() {
        return session.value();
    }

    public UUID branchId() {
        return branch.value();
    }

    public UUID turnId() {
        return turn.value();
    }

    public UUID taskId() {
        return task.value();
    }

    public UUID runId() {
        return run.value();
    }

    public UUID executionId() {
        return value(execution);
    }

    public UUID workspaceId() {
        return value(workspace);
    }

    public UUID toolCallId() {
        return value(toolCall);
    }

    /**
     * Returns an immutable, JSON-ready snapshot. Null optional coordinates are omitted.
     */
    @Override
    public Map<String, Object> toTraceMap() {
        Map<String, Object> fields = new LinkedHashMap<>();
        put(fields, "sessionId", sessionId());
        put(fields, "branchId", branchId());
        put(fields, "turnId", turnId());
        put(fields, "taskId", taskId());
        put(fields, "runId", runId());
        put(fields, "executionId", executionId());
        put(fields, "workspaceId", workspaceId());
        put(fields, "toolCallId", toolCallId());
        return AgentRuntimeImmutableMaps.copyNestedNonNullValues(fields);
    }

    /**
     * Removes every reserved field before applying the authoritative typed envelope.
     */
    public Map<String, Object> enrichTraceDetails(Map<String, Object> details) {
        Map<String, Object> enriched = withoutReservedKeys(details);
        enriched.putAll(toTraceMap());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(enriched);
    }

    private AcceptedTurnCoordinates acceptedTurn() {
        return new AcceptedTurnCoordinates(session, branch, turn);
    }

    private Map<String, Object> withoutReservedKeys(Map<String, Object> details) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (details != null) {
            details.forEach((key, value) -> {
                if (key != null && !RESERVED_TRACE_KEYS.contains(key)) {
                    result.put(key, value);
                }
            });
        }
        return result;
    }

    private static void put(Map<String, Object> target, String key, UUID value) {
        if (value != null) {
            target.put(key, value.toString());
        }
    }

    private static UUID requireUuid(UUID value, String name) {
        UUID required = Objects.requireNonNull(value, name);
        if (NIL_UUID.equals(required)) {
            throw new IllegalArgumentException(name + " must not be the nil UUID");
        }
        return required;
    }

    private static UUID value(CorrelationId id) {
        return id == null ? null : id.value();
    }

    private static void validateNoConflation(UUID... ids) {
        Set<UUID> distinct = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id != null && !distinct.add(id)) {
                throw new IllegalArgumentException("Correlation coordinates must not be conflated: " + id);
            }
        }
    }

    private boolean usesCoordinate(UUID candidate) {
        return candidate != null && (
            candidate.equals(sessionId())
                || candidate.equals(branchId())
                || candidate.equals(turnId())
                || candidate.equals(taskId())
                || candidate.equals(runId())
                || candidate.equals(executionId())
                || candidate.equals(workspaceId())
        );
    }

    @Override
    public boolean equals(Object value) {
        if (this == value) {
            return true;
        }
        if (!(value instanceof AgentRuntimeCorrelationIds other)) {
            return false;
        }
        return session.equals(other.session)
            && branch.equals(other.branch)
            && turn.equals(other.turn)
            && task.equals(other.task)
            && run.equals(other.run)
            && Objects.equals(execution, other.execution)
            && Objects.equals(workspace, other.workspace)
            && Objects.equals(toolCall, other.toolCall);
    }

    @Override
    public int hashCode() {
        return Objects.hash(session, branch, turn, task, run, execution, workspace, toolCall);
    }

    @Override
    public String toString() {
        return "AgentRuntimeCorrelationIds" + toTraceMap();
    }

    public sealed interface CorrelationId permits
        SessionId,
        BranchId,
        TurnId,
        TaskId,
        RunId,
        ExecutionId,
        WorkspaceId,
        ToolCallId {
        UUID value();
    }

    public record SessionId(UUID value) implements CorrelationId {
        public SessionId {
            value = requireUuid(value, "sessionId");
        }
    }

    public record BranchId(UUID value) implements CorrelationId {
        public BranchId {
            value = requireUuid(value, "branchId");
        }
    }

    public record TurnId(UUID value) implements CorrelationId {
        public TurnId {
            value = requireUuid(value, "turnId");
        }
    }

    public record TaskId(UUID value) implements CorrelationId {
        public TaskId {
            value = requireUuid(value, "taskId");
        }
    }

    public record RunId(UUID value) implements CorrelationId {
        public RunId {
            value = requireUuid(value, "runId");
        }
    }

    public record ExecutionId(UUID value) implements CorrelationId {
        public ExecutionId {
            value = requireUuid(value, "executionId");
        }
    }

    public record WorkspaceId(UUID value) implements CorrelationId {
        public WorkspaceId {
            value = requireUuid(value, "workspaceId");
        }
    }

    public record ToolCallId(UUID value) implements CorrelationId {
        public ToolCallId {
            value = requireUuid(value, "toolCallId");
        }
    }

    public record AcceptedTurnCoordinates(
        SessionId sessionId,
        BranchId branchId,
        TurnId turnId
    ) {
        public AcceptedTurnCoordinates {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(branchId, "branchId");
            Objects.requireNonNull(turnId, "turnId");
        }
    }
}
