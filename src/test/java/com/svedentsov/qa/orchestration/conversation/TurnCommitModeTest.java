package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TurnCommitModeTest {

    @Test
    void modeIsSealedToConversationAndRuntimeAuthorities() {
        assertThat(TurnCommitMode.class.isSealed()).isTrue();
        assertThat(TurnCommitMode.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(
                        TurnCommitMode.Conversation.class,
                        TurnCommitMode.Runtime.class
                );
    }

    @Test
    void conversationModeSnapshotsOnlyArbitraryRagCitations() {
        SourceCitation citation = citation("chunk-1");
        List<SourceCitation> citations = new ArrayList<>(List.of(citation));

        TurnCommitMode.Conversation mode = new TurnCommitMode.Conversation(citations);
        citations.clear();

        assertThat(mode.sourceCitations()).containsExactly(citation);
        assertThat(mode.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
        assertThatThrownBy(() -> mode.sourceCitations().add(citation("chunk-2")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void runtimeModePreservesExactOrderedEvidenceManifest() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> evidence = new ArrayList<>(List.of(second, first));

        TurnCommitMode.Runtime mode = new TurnCommitMode.Runtime(
                correlation(),
                evidence,
                AgentRuntimeStatus.COMPLETED
        );
        evidence.clear();

        assertThat(mode.evidenceIds()).containsExactly(second, first);
        assertThat(mode.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
        assertThatThrownBy(() -> mode.evidenceIds().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void runtimeModeRejectsNullOrDuplicateEvidenceIds() {
        UUID duplicate = UUID.randomUUID();

        assertThatThrownBy(() -> new TurnCommitMode.Runtime(
                correlation(),
                List.of(duplicate, duplicate),
                AgentRuntimeStatus.COMPLETED
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("duplicates");

        assertThatThrownBy(() -> new TurnCommitMode.Runtime(
                correlation(),
                Arrays.asList(UUID.randomUUID(), null),
                AgentRuntimeStatus.COMPLETED
        )).isInstanceOf(NullPointerException.class).hasMessageContaining("evidenceIds");
    }

    @Test
    void runtimeStatusAndCorrelationAreExplicit() {
        assertThatThrownBy(() -> new TurnCommitMode.Runtime(
                null,
                List.of(),
                AgentRuntimeStatus.COMPLETED
        )).isInstanceOf(NullPointerException.class).hasMessage("correlation");

        assertThatThrownBy(() -> new TurnCommitMode.Runtime(
                correlation(),
                List.of(),
                null
        )).isInstanceOf(NullPointerException.class).hasMessage("runtimeStatus");
    }

    private AgentRuntimeCorrelationIds correlation() {
        return correlation(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
        );
    }

    static AgentRuntimeCorrelationIds correlation(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID taskId
    ) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(branchId),
                        new AgentRuntimeCorrelationIds.TurnId(turnId)
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }

    static SourceCitation citation(String chunkId) {
        return new SourceCitation("knowledge.md", "answer", Map.of("page", 1), chunkId, 0.9f);
    }
}
