package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TurnJournalConversationAdapterTest {

    @Test
    void acceptedTurnStartsTheCommandJournalWithPublicHashedPayload() {
        TurnJournalWriter writer = writer();
        Instant databasePrecisionTime = Instant.parse("2026-07-11T09:00:00.123456789Z");
        TurnJournalConversationAdapter adapter = new TurnJournalConversationAdapter(
                writer,
                () -> databasePrecisionTime
        );
        AcceptedUserTurn turn = turn();

        StepVerifier.create(adapter.accepted(turn, "qa-owner")).verifyComplete();

        TurnJournalAppendCommand event = capture(writer, 1).getFirst();
        UUID canonicalId = TurnJournalIdentity.canonicalIdForClientTurn(turn.commandId());
        assertThat(event.journalId()).isEqualTo(canonicalId);
        assertThat(event.commandId()).isEqualTo(canonicalId);
        assertThat(canonicalId)
                .isNotEqualTo(turn.commandId())
                .isNotEqualTo(turn.sessionId())
                .isNotEqualTo(turn.branchId())
                .isNotEqualTo(turn.turnId());
        assertThat(event.kind()).isEqualTo(TurnJournalAppendCommand.Kind.TURN_ACCEPTED);
        assertThat(event.visibility()).isEqualTo(TurnJournalAppendCommand.Visibility.PUBLIC);
        assertThat(event.idempotencyKey()).isEqualTo("turn-accepted-v1");
        assertThat(event.occurredAt()).isEqualTo(
                Instant.parse("2026-07-11T09:00:00.123456Z"));
        assertThat(event.payload()).containsEntry("userMessageId", turn.userMessageId().toString());
        assertThat(event.payload().get("contentHash").toString()).hasSize(64);
        assertThat(event.payload()).doesNotContainValue(turn.userContent());
    }

    @Test
    void successfulAssistantAppendsInternalCommitThenOnePublicTerminal() {
        TurnJournalWriter writer = writer();
        TurnJournalConversationAdapter adapter = new TurnJournalConversationAdapter(
                writer,
                () -> Instant.parse("2026-07-11T09:00:00Z")
        );
        AcceptedUserTurn turn = turn();
        UUID taskId = UUID.randomUUID();
        String secret = "token=SECRET_VALUE";
        SaveTurnCommand command = SaveTurnCommand.conversation(
                turn,
                taskId,
                new AssistantPayload(
                        "answer " + secret,
                        "private prompt",
                        new ModelUsage("gpt-test", 10, 5, 15, 100L),
                        List.of(Map.of("event", "done", "authorization", "Bearer SECRET_VALUE"))
                ),
                List.of()
        );
        TurnWriteResult result = TurnWriteResult.from(command, UUID.randomUUID());

        StepVerifier.create(adapter.committed(command, result, "qa-owner")).verifyComplete();

        List<TurnJournalAppendCommand> events = capture(writer, 2);
        assertThat(events).extracting(TurnJournalAppendCommand::kind)
                .containsExactly(
                        TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED,
                        TurnJournalAppendCommand.Kind.TURN_TERMINAL
                );
        TurnJournalAppendCommand assistant = events.getFirst();
        assertThat(assistant.taskId()).isEqualTo(taskId);
        assertThat(assistant.assistantMessageId()).isEqualTo(result.assistantMessageId());
        assertThat(assistant.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
        assertThat(assistant.visibility()).isEqualTo(TurnJournalAppendCommand.Visibility.INTERNAL);
        assertThat(assistant.payload().toString()).doesNotContain("SECRET_VALUE");
        TurnJournalAppendCommand terminal = events.getLast();
        assertThat(terminal.terminal()).isTrue();
        assertThat(terminal.visibility()).isEqualTo(TurnJournalAppendCommand.Visibility.PUBLIC);
        assertThat(terminal.outcome()).isEqualTo(TurnOutcome.SUCCEEDED);
    }

    @Test
    void pendingApprovalAppendsCheckpointedAssistantWithoutTrueTerminal() {
        TurnJournalWriter writer = writer();
        TurnJournalConversationAdapter adapter = new TurnJournalConversationAdapter(
                writer,
                () -> Instant.parse("2026-07-11T09:00:00Z")
        );
        AcceptedUserTurn turn = turn();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(turn.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(turn.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(turn.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        SaveTurnCommand command = SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("approval required"),
                correlation,
                List.of(),
                AgentRuntimeStatus.PENDING_APPROVAL
        );

        StepVerifier.create(adapter.committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID()),
                        "qa-owner"
                ))
                .verifyComplete();

        TurnJournalAppendCommand event = capture(writer, 1).getFirst();
        assertThat(event.kind()).isEqualTo(TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED);
        assertThat(event.outcome()).isEqualTo(TurnOutcome.PENDING_APPROVAL);
        assertThat(event.terminal()).isFalse();
        assertThat(event.runtimeRunId()).isEqualTo(correlation.runId());
    }

    @Test
    void evidenceBackedRuntimeWithoutNativeTranscriptOmitsOnlyJournalRunId() {
        TurnJournalWriter writer = writer();
        TurnJournalConversationAdapter adapter = new TurnJournalConversationAdapter(
                writer,
                () -> Instant.parse("2026-07-11T09:00:00Z")
        );
        AcceptedUserTurn turn = turn();
        UUID taskId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(turn.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(turn.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(turn.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
        SaveTurnCommand command = SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("grounded answer"),
                correlation,
                List.of(evidenceId),
                AgentRuntimeStatus.COMPLETED,
                false
        );

        StepVerifier.create(adapter.committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID()),
                        "qa-owner"
                ))
                .verifyComplete();

        List<TurnJournalAppendCommand> events = capture(writer, 2);
        assertThat(events).allSatisfy(event -> assertThat(event.runtimeRunId()).isNull());
        assertThat(events.getFirst().payload())
                .containsEntry("evidenceIds", List.of(evidenceId.toString()));
        assertThat(events.getFirst().kind())
                .isEqualTo(TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED);
        assertThat(events.getLast().kind())
                .isEqualTo(TurnJournalAppendCommand.Kind.TURN_TERMINAL);
    }

    private TurnJournalWriter writer() {
        TurnJournalWriter writer = mock(TurnJournalWriter.class);
        when(writer.append(any(TurnJournalAppendCommand.class)))
                .thenReturn(Mono.just(mock(TurnJournalWriter.AppendResult.class)));
        return writer;
    }

    private List<TurnJournalAppendCommand> capture(TurnJournalWriter writer, int count) {
        ArgumentCaptor<TurnJournalAppendCommand> captor =
                ArgumentCaptor.forClass(TurnJournalAppendCommand.class);
        verify(writer, times(count)).append(captor.capture());
        return captor.getAllValues();
    }

    private AcceptedUserTurn turn() {
        UUID turnId = UUID.randomUUID();
        return new AcceptedUserTurn(
                UUID.randomUUID(),
                turnId,
                UUID.randomUUID(),
                turnId,
                "Investigate flaky checkout",
                InteractionMode.AGENT,
                UUID.randomUUID(),
                null
        );
    }
}
