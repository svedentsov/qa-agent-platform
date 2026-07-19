package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SaveTurnCommandTest {

    @Test
    void conversationFactoryCarriesOnlyConversationCitationAuthority() {
        AcceptedUserTurn turn = acceptedTurn();
        SourceCitation citation = TurnCommitModeTest.citation("rag-1");

        SaveTurnCommand command = SaveTurnCommand.conversation(
                turn,
                null,
                AssistantPayload.of("answer"),
                List.of(citation)
        );

        assertThat(command.commitMode()).isInstanceOf(TurnCommitMode.Conversation.class);
        assertThat(((TurnCommitMode.Conversation) command.commitMode()).sourceCitations())
                .containsExactly(citation);
        assertThat(command.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
    }

    @Test
    void conversationFactoryCarriesExplicitNonSuccessfulOutcome() {
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn(),
                UUID.randomUUID(),
                AssistantPayload.of("partial answer"),
                List.of(),
                TurnOutcome.PARTIAL
        );

        assertThat(command.outcome()).isEqualTo(TurnOutcome.PARTIAL);
    }

    @Test
    void runtimeFactoryAcceptsOnlyExactAcceptedCoordinates() {
        AcceptedUserTurn turn = acceptedTurn();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = TurnCommitModeTest.correlation(
                turn.sessionId(),
                turn.branchId(),
                turn.turnId(),
                taskId
        );

        SaveTurnCommand command = SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("grounded answer"),
                correlation,
                List.of(evidenceId),
                AgentRuntimeStatus.COMPLETED
        );

        TurnCommitMode.Runtime mode = (TurnCommitMode.Runtime) command.commitMode();
        assertThat(mode.correlation()).isEqualTo(correlation);
        assertThat(mode.evidenceIds()).containsExactly(evidenceId);
        assertThat(mode.runtimeStatus()).isEqualTo(AgentRuntimeStatus.COMPLETED);
        assertThat(command.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
    }

    @Test
    void runtimeFactoryRejectsMissingTaskId() {
        AcceptedUserTurn turn = acceptedTurn();
        AgentRuntimeCorrelationIds correlation = TurnCommitModeTest.correlation(
                turn.sessionId(),
                turn.branchId(),
                turn.turnId(),
                UUID.randomUUID()
        );

        assertThatThrownBy(() -> SaveTurnCommand.runtime(
                turn,
                null,
                AssistantPayload.of("answer"),
                correlation,
                List.of(),
                AgentRuntimeStatus.COMPLETED
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("taskId is required");
    }

    @Test
    void runtimeFactoryRejectsEveryMismatchedCoordinate() {
        AcceptedUserTurn turn = acceptedTurn();
        UUID taskId = UUID.randomUUID();

        assertMismatch(turn, taskId, TurnCommitModeTest.correlation(
                UUID.randomUUID(), turn.branchId(), turn.turnId(), taskId
        ), "session");
        assertMismatch(turn, taskId, TurnCommitModeTest.correlation(
                turn.sessionId(), UUID.randomUUID(), turn.turnId(), taskId
        ), "branch");
        assertMismatch(turn, taskId, TurnCommitModeTest.correlation(
                turn.sessionId(), turn.branchId(), UUID.randomUUID(), taskId
        ), "turn");
        assertMismatch(turn, taskId, TurnCommitModeTest.correlation(
                turn.sessionId(), turn.branchId(), turn.turnId(), UUID.randomUUID()
        ), "task");
    }

    @Test
    void writeResultUsesCanonicalCommandCoordinatesAndConversationCitations() {
        AcceptedUserTurn turn = acceptedTurn();
        UUID taskId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        SourceCitation citation = TurnCommitModeTest.citation("rag-1");
        SaveTurnCommand command = SaveTurnCommand.conversation(
                turn,
                taskId,
                AssistantPayload.of("answer"),
                List.of(citation)
        );

        TurnWriteResult result = TurnWriteResult.from(command, assistantId);

        assertThat(result.assistantMessageId()).isEqualTo(assistantId);
        assertThat(result.sessionId()).isEqualTo(turn.sessionId());
        assertThat(result.branchId()).isEqualTo(turn.branchId());
        assertThat(result.turnId()).isEqualTo(turn.turnId());
        assertThat(result.taskId()).isEqualTo(taskId);
        assertThat(result.commitMode()).isSameAs(command.commitMode());
        assertThat(result.sourceCitations()).containsExactly(citation);
    }

    @Test
    void runtimeWriteResultSnapshotsCommittedLedgerProjection() {
        AcceptedUserTurn turn = acceptedTurn();
        UUID taskId = UUID.randomUUID();
        SaveTurnCommand command = SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("grounded answer"),
                TurnCommitModeTest.correlation(
                        turn.sessionId(), turn.branchId(), turn.turnId(), taskId
                ),
                List.of(UUID.randomUUID()),
                AgentRuntimeStatus.COMPLETED
        );
        SourceCitation projected = TurnCommitModeTest.citation("evidence-1");
        List<SourceCitation> citations = new ArrayList<>(List.of(projected));

        TurnWriteResult result = TurnWriteResult.from(command, UUID.randomUUID(), citations);
        citations.clear();

        assertThat(result.sourceCitations()).containsExactly(projected);
        assertThatThrownBy(() -> result.sourceCitations().add(projected))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void directRuntimeWriteResultRejectsCorrelationDrift() {
        AcceptedUserTurn turn = acceptedTurn();
        UUID taskId = UUID.randomUUID();
        TurnCommitMode.Runtime runtime = new TurnCommitMode.Runtime(
                TurnCommitModeTest.correlation(
                        turn.sessionId(), turn.branchId(), turn.turnId(), taskId
                ),
                List.of(),
                AgentRuntimeStatus.FAILED
        );

        assertThatThrownBy(() -> new TurnWriteResult(
                UUID.randomUUID(),
                UUID.randomUUID(),
                turn.branchId(),
                turn.turnId(),
                taskId,
                runtime,
                List.of()
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("session");
    }

    private void assertMismatch(
            AcceptedUserTurn turn,
            UUID taskId,
            AgentRuntimeCorrelationIds correlation,
            String coordinate
    ) {
        assertThatThrownBy(() -> SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("answer"),
                correlation,
                List.of(),
                AgentRuntimeStatus.COMPLETED
        )).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(coordinate);
    }

    private AcceptedUserTurn acceptedTurn() {
        UUID turnId = UUID.randomUUID();
        return new AcceptedUserTurn(
                UUID.randomUUID(),
                turnId,
                UUID.randomUUID(),
                turnId,
                "question",
                InteractionMode.AGENT
        );
    }
}
