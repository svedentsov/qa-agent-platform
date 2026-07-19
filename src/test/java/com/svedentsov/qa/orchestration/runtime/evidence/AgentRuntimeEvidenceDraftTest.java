package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeEvidenceDraftTest {

    @Test
    void boundsAndRedactsTheExactExcerptMetadataSnapshot() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("authorization", "Bearer private-token");
        metadata.put("nested", new LinkedHashMap<>(Map.of("value", "kept")));
        String excerpt = "x".repeat(AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS + 20);

        AgentRuntimeEvidenceDraft draft = new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), 1, "chunk-1", excerpt,
                EvidenceRetrievalMethod.SOURCE_READ, 0.9d, metadata
        );

        metadata.put("late", "mutation");
        assertThat(draft.excerpt()).hasSize(AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS);
        assertThat(draft.metadata().toString()).doesNotContain("private-token", "mutation");
        assertThatThrownBy(() -> draft.metadata().put("new", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsInvalidCoordinatesAndScores() {
        UUID runId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        assertThatThrownBy(() -> new AgentRuntimeEvidenceDraft(
                runId, null, null, null, toolCallId, -1, "chunk", "excerpt",
                EvidenceRetrievalMethod.RAW, null, Map.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentRuntimeEvidenceDraft(
                runId, null, null, null, toolCallId, 0, "chunk", "excerpt",
                EvidenceRetrievalMethod.RAW, Double.NaN, Map.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentRuntimeEvidenceDraft(
                runId, UUID.randomUUID(), null, UUID.randomUUID(), toolCallId, 0,
                "chunk", "excerpt", EvidenceRetrievalMethod.RAW, null, Map.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all present or all absent");
        assertThatThrownBy(() -> new AgentRuntimeEvidenceDraft(
                runId, UUID.randomUUID(), UUID.randomUUID(), toolCallId, toolCallId, 0,
                "chunk", "excerpt", EvidenceRetrievalMethod.RAW, null, Map.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be conflated");
    }

    @Test
    void createsDraftOnlyFromAnActiveToolCallCorrelation() {
        AgentRuntimeCorrelationIds base = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );

        assertThatThrownBy(() -> AgentRuntimeEvidenceDraft.forToolCall(
                base, 0, "chunk", "excerpt", EvidenceRetrievalMethod.SOURCE_READ, 1.0d, Map.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("toolCallId");

        AgentRuntimeCorrelationIds active = base.withNewToolCallId();
        AgentRuntimeEvidenceDraft draft = AgentRuntimeEvidenceDraft.forToolCall(
                active, 2, "chunk", "excerpt", EvidenceRetrievalMethod.SOURCE_SEARCH, 0.7d, Map.of()
        );

        assertThat(draft.runId()).isEqualTo(active.runId());
        assertThat(draft.sessionId()).isEqualTo(active.sessionId());
        assertThat(draft.branchId()).isEqualTo(active.branchId());
        assertThat(draft.turnId()).isEqualTo(active.turnId());
        assertThat(draft.toolCallId()).isEqualTo(active.toolCallId());
    }
}
