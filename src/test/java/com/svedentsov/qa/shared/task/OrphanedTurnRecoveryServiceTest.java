package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnCommitMode;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.journal.TurnJournalIdentity;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.stream.AssistantEventJournalRepository;
import com.svedentsov.qa.orchestration.stream.AssistantStreamCursor;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrphanedTurnRecoveryServiceTest {

    private final OrphanedTurnRecoveryRepository repository = mock(OrphanedTurnRecoveryRepository.class);
    private final TurnWriter turnWriter = mock(TurnWriter.class);
    private final AssistantEventJournalRepository eventJournal = mock(AssistantEventJournalRepository.class);
    private final OrphanedTurnRecoveryService service = new OrphanedTurnRecoveryService(
            repository,
            turnWriter,
            eventJournal,
            new SecurityContextAccessor("")
    );

    @Test
    void writesDurableFailureIntoExactUserOnlyTurnAndClosesWireStream() {
        OrphanedTurnRecoveryCandidate candidate = candidate(null);
        when(repository.findForTask(candidate.taskId())).thenReturn(Mono.just(candidate));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });
        AssistantStreamCursor cursor = new AssistantStreamCursor(
                UUID.randomUUID(), candidate.clientTurnId(), 2, false);
        when(eventJournal.findByCommand(candidate.clientTurnId())).thenReturn(Mono.just(cursor));
        when(eventJournal.append(
                eq(cursor),
                eq(candidate.sessionId()),
                any(),
                eq("failed"),
                any(),
                eq(true),
                any(),
                any()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.recover(candidate.taskId()))
                .expectNext(true)
                .verifyComplete();

        ArgumentCaptor<SaveTurnCommand> command = ArgumentCaptor.forClass(SaveTurnCommand.class);
        verify(turnWriter).save(command.capture());
        assertThat(command.getValue().acceptedTurn().commandId()).isEqualTo(candidate.clientTurnId());
        assertThat(command.getValue().acceptedTurn().userMessageId()).isEqualTo(candidate.userMessageId());
        assertThat(command.getValue().assistant().content())
                .isEqualTo(OrphanedTurnRecoveryService.USER_MESSAGE);
        assertThat(command.getValue().commitMode()).isInstanceOf(TurnCommitMode.Conversation.class);
        assertThat(command.getValue().outcome().name()).isEqualTo("FAILED");
        verify(eventJournal).append(
                eq(cursor),
                eq(candidate.sessionId()),
                any(),
                eq("failed"),
                any(),
                eq(true),
                any(),
                any()
        );
    }

    @Test
    void preservesExistingNativeRunCorrelationDuringRecovery() {
        UUID runId = UUID.randomUUID();
        OrphanedTurnRecoveryCandidate candidate = candidate(runId);
        when(repository.findOutstanding(200)).thenReturn(Flux.just(candidate));
        when(turnWriter.save(any(SaveTurnCommand.class))).thenAnswer(invocation -> {
            SaveTurnCommand command = invocation.getArgument(0);
            return Mono.just(TurnWriteResult.from(command, UUID.randomUUID()));
        });
        when(eventJournal.findByCommand(candidate.clientTurnId())).thenReturn(Mono.empty());

        StepVerifier.create(service.recoverOutstanding())
                .expectNext(1L)
                .verifyComplete();

        ArgumentCaptor<SaveTurnCommand> command = ArgumentCaptor.forClass(SaveTurnCommand.class);
        verify(turnWriter).save(command.capture());
        assertThat(command.getValue().commitMode()).isInstanceOfSatisfying(
                TurnCommitMode.Runtime.class,
                runtime -> {
                    assertThat(runtime.correlation().runId()).isEqualTo(runId);
                    assertThat(runtime.runtimeStatus()).isEqualTo(AgentRuntimeStatus.FAILED);
                }
        );
    }

    private OrphanedTurnRecoveryCandidate candidate(UUID runId) {
        UUID clientTurnId = UUID.randomUUID();
        return new OrphanedTurnRecoveryCandidate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                clientTurnId,
                clientTurnId,
                clientTurnId,
                TurnJournalIdentity.canonicalIdForClientTurn(clientTurnId),
                runId,
                "user request",
                AssistantInteractionMode.AGENT,
                "qa-user",
                UUID.randomUUID().toString()
        );
    }
}
