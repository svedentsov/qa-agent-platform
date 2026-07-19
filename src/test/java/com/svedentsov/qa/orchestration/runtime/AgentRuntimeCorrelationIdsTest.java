package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCorrelationIdsTest {

    @Test
    void acceptedTurnsShareStableSessionBranchWhileDurableTurnIdsStayDistinct() {
        UUID sessionId = UUID.randomUUID();
        UUID firstMessageId = UUID.randomUUID();
        UUID secondMessageId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();

        AcceptedUserTurn firstTurn = new AcceptedUserTurn(
                sessionId,
                firstMessageId,
                "read the selected source",
                InteractionMode.AGENT
        );
        AcceptedUserTurn secondTurn = new AcceptedUserTurn(
                sessionId,
                secondMessageId,
                "continue with the same source",
                InteractionMode.AGENT
        );
        AcceptedUserTurn otherSessionTurn = new AcceptedUserTurn(
                otherSessionId,
                UUID.randomUUID(),
                "other session",
                InteractionMode.AGENT
        );

        assertThat(firstTurn.turnId()).isEqualTo(firstMessageId);
        assertThat(secondTurn.turnId()).isEqualTo(secondMessageId).isNotEqualTo(firstTurn.turnId());
        assertThat(firstTurn.branchId())
                .isEqualTo(AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId))
                .isEqualTo(secondTurn.branchId())
                .isNotEqualTo(sessionId)
                .isNotEqualTo(firstMessageId);
        assertThat(otherSessionTurn.branchId()).isNotEqualTo(firstTurn.branchId());
    }

    @Test
    void typedContextEnvelopeIsNotReconstructedFromStringMaps() {
        AgentRuntimeCorrelationIds ids = requiredIds();

        AgentContext typed = new AgentContext(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, ids));
        AgentContext serialized = new AgentContext(Map.of(
                AgentRuntimeCorrelationIds.CONTEXT_KEY,
                ids.toTraceMap()
        ));

        assertThat(AgentRuntimeCorrelationIds.from(typed)).isSameAs(ids);
        assertThat(AgentRuntimeCorrelationIds.from(serialized)).isNull();
    }

    @Test
    void traceSnapshotIsImmutableRedactedAndDoesNotInventOptionalCoordinates() {
        AgentRuntimeCorrelationIds ids = requiredIds();
        Map<String, Object> mutable = new LinkedHashMap<>();
        mutable.put("password", "SECRET-password");
        mutable.put("status", "SUCCESS");
        mutable.put("executionId", UUID.randomUUID().toString());
        mutable.put("workspaceId", UUID.randomUUID().toString());
        mutable.put("toolCallId", UUID.randomUUID().toString());
        mutable.put("details", Map.of("providerToolCallId", "provider-call-1"));

        Map<String, Object> enriched = ids.enrichTraceDetails(mutable);
        Map<String, Object> redacted = AgentRuntimeRedactor.redactMap(enriched);
        mutable.put("status", "CHANGED");

        assertThat(redacted)
                .containsAllEntriesOf(ids.toTraceMap())
                .containsEntry("password", AgentRuntimeRedactor.REDACTED)
                .containsEntry("status", "SUCCESS")
                .doesNotContainKeys("executionId", "workspaceId", "toolCallId");
        assertThat(((Map<?, ?>) redacted.get("details")).get("providerToolCallId"))
                .isEqualTo("provider-call-1");
        assertThatThrownBy(() -> enriched.put("runId", UUID.randomUUID().toString()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void toolCallCopyKeepsBaseCoordinatesAndUsesASeparateId() {
        AgentRuntimeCorrelationIds base = requiredIds();
        AgentRuntimeCorrelationIds first = base.withNewToolCallId();
        AgentRuntimeCorrelationIds second = base.withNewToolCallId();

        assertThat(first.withoutToolCallId()).isEqualTo(base);
        assertThat(second.withoutToolCallId()).isEqualTo(base);
        assertThat(first.toolCallId()).isNotNull().isNotEqualTo(second.toolCallId());
        assertThat(first.toTraceMap()).containsAllEntriesOf(base.toTraceMap());
    }

    @Test
    void realExecutionAndWorkspaceCoordinatesArePreservedWhenProvided() {
        UUID executionId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        AgentRuntimeCorrelationIds ids = AgentRuntimeCorrelationIds.forAcceptedTurn(
                coordinates(),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.ExecutionId(executionId),
                new AgentRuntimeCorrelationIds.WorkspaceId(workspaceId)
        );

        assertThat(ids.toTraceMap())
                .containsEntry("executionId", executionId.toString())
                .containsEntry("workspaceId", workspaceId.toString());
    }

    @Test
    void rejectsNilAndConflatedCoordinates() {
        AgentRuntimeCorrelationIds ids = requiredIds();
        UUID conflated = UUID.randomUUID();

        assertThatThrownBy(() -> AgentRuntimeCorrelationIds.forAcceptedTurn(
                coordinates(),
                new AgentRuntimeCorrelationIds.TaskId(conflated),
                new AgentRuntimeCorrelationIds.RunId(conflated),
                null,
                null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be conflated");

        assertThatThrownBy(() -> new AgentRuntimeCorrelationIds.SessionId(new UUID(0L, 0L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sessionId");
        assertThat(ids).isNotNull();
    }

    private AgentRuntimeCorrelationIds requiredIds() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                coordinates(),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }

    private AgentRuntimeCorrelationIds.AcceptedTurnCoordinates coordinates() {
        return new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
        );
    }
}
