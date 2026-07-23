package com.svedentsov.qa.orchestration.stream;

import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.AssistantFailureDetails;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantTurnStreamProjectionTest {

    @Test
    void nonStreamingTurnKeepsCanonicalCommitWithoutInventingTransportStream() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        SaveTurnCommand command = conversation();
        when(repository.findByCommand(command.acceptedTurn().commandId())).thenReturn(Mono.empty());

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        verify(repository, never()).append(any(), any(), anyString(), anyString(), any(), any(Boolean.class), any());
    }

    @Test
    void persistedAssistantIsProjectedBeforeTheSingleTerminalEnvelope() {
        AssistantEventJournalRepository repository = repository();
        SaveTurnCommand command = conversation();
        UUID assistantId = UUID.randomUUID();

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, assistantId)
                ))
                .verifyComplete();

        List<AssistantEventPayload> payloads = capturedPayloads(repository);
        assertThat(payloads).extracting(Object::getClass)
                .containsExactly(
                        AssistantEventPayload.Content.class,
                        AssistantEventPayload.Trace.class,
                        AssistantEventPayload.Statistics.class,
                        AssistantEventPayload.Completed.class
                );
        ArgumentCaptor<Boolean> terminal = ArgumentCaptor.forClass(Boolean.class);
        verify(repository, org.mockito.Mockito.times(4)).append(
                any(), any(), anyString(), anyString(), any(), terminal.capture(), any()
        );
        assertThat(terminal.getAllValues()).containsExactly(false, false, false, true);
        AssistantEventPayload.Completed completed =
                (AssistantEventPayload.Completed) payloads.getLast();
        assertThat(completed.outcome()).isEqualTo(AssistantTurnOutcome.SUCCEEDED);
    }

    @Test
    void longAssistantContentUsesDurableResumeSizedChunksWithoutSplittingSurrogatePairs() {
        AssistantEventJournalRepository repository = repository();
        String answer = "a".repeat(79) + "🙂" + "b".repeat(95);
        SaveTurnCommand command = conversation(answer);

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        List<String> content = capturedPayloads(repository).stream()
                .filter(AssistantEventPayload.Content.class::isInstance)
                .map(AssistantEventPayload.Content.class::cast)
                .map(AssistantEventPayload.Content::text)
                .toList();
        assertThat(content).hasSizeGreaterThan(1);
        assertThat(content).allMatch(chunk -> chunk.length() <= 80);
        assertThat(String.join("", content)).isEqualTo(answer);
        assertThat(content).noneMatch(chunk -> chunk.endsWith("\uD83D"));
    }

    @Test
    void veryLargeAssistantContentCapsDurableChunkAmplification() {
        AssistantEventJournalRepository repository = repository();
        String answer = "large-answer-".repeat(4_000);
        SaveTurnCommand command = conversation(answer);

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        List<String> content = capturedPayloads(repository).stream()
                .filter(AssistantEventPayload.Content.class::isInstance)
                .map(AssistantEventPayload.Content.class::cast)
                .map(AssistantEventPayload.Content::text)
                .toList();
        assertThat(content).hasSizeLessThanOrEqualTo(256);
        assertThat(String.join("", content)).isEqualTo(answer);
    }

    @Test
    void pendingApprovalPublishesAResumableBoundaryWithoutClosingTheStream() {
        AssistantEventJournalRepository repository = repository();
        SaveTurnCommand command = pendingApproval();

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        List<AssistantEventPayload> payloads = capturedPayloads(repository);
        assertThat(payloads.getLast()).isInstanceOfSatisfying(
                AssistantEventPayload.Completed.class,
                completed -> assertThat(completed.outcome())
                        .isEqualTo(AssistantTurnOutcome.PENDING_APPROVAL)
        );
        ArgumentCaptor<Boolean> terminal = ArgumentCaptor.forClass(Boolean.class);
        verify(repository, org.mockito.Mockito.times(payloads.size())).append(
                any(), any(), anyString(), anyString(), any(), terminal.capture(), any()
        );
        assertThat(terminal.getAllValues()).allMatch(value -> !value);
    }

    @Test
    void blockedTurnPublishesCanonicalPolicyDenialFailure() {
        AssistantEventJournalRepository repository = repository();
        SaveTurnCommand command = blocked();

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        List<AssistantEventPayload> payloads = capturedPayloads(repository);
        assertThat(payloads).hasSize(2);
        assertThat(payloads.getFirst()).isInstanceOf(AssistantEventPayload.Content.class);
        assertThat(payloads.getLast()).isInstanceOfSatisfying(
                AssistantEventPayload.Failed.class,
                failed -> {
                    assertThat(failed.outcome()).isEqualTo(AssistantTurnOutcome.BLOCKED);
                    assertThat(failed.error().code()).isEqualTo(AssistantErrorCode.POLICY_DENIED);
                    assertThat(failed.error().safeMessage())
                            .isEqualTo("Запрос отклонён политикой безопасности.");
                }
        );
        ArgumentCaptor<Boolean> terminal = ArgumentCaptor.forClass(Boolean.class);
        ArgumentCaptor<AssistantTurnOutcome> outcomes = ArgumentCaptor.forClass(AssistantTurnOutcome.class);
        verify(repository, org.mockito.Mockito.times(2)).append(
                any(), any(), anyString(), anyString(), any(), terminal.capture(), outcomes.capture()
        );
        assertThat(terminal.getAllValues()).containsExactly(false, true);
        assertThat(outcomes.getAllValues())
                .containsExactly(AssistantTurnOutcome.PARTIAL, AssistantTurnOutcome.BLOCKED);
    }

    @Test
    void failedConversationAtomicallyProjectsPublicErrorAndRestrictedDiagnostics() {
        AssistantEventJournalRepository repository = repository();
        Map<String, Object> diagnostics = Map.of(
                "errorCode", "INTEGRITY_FAILURE",
                "failureCode", "SOURCE_FORBIDDEN",
                "diagnosticAvailable", true
        );
        AssistantFailureDetails failure = new AssistantFailureDetails(
                new AssistantError(
                        AssistantErrorCode.INTEGRITY_FAILURE,
                        "The selected source is unavailable.",
                        "assistant-source-test"
                ),
                diagnostics
        );
        SaveTurnCommand command = SaveTurnCommand.conversation(
                turn(),
                UUID.randomUUID(),
                new AssistantPayload(
                        "The selected source is unavailable.",
                        null,
                        ModelUsage.empty(),
                        List.of(),
                        failure
                ),
                List.of(),
                TurnOutcome.FAILED
        );

        StepVerifier.create(new AssistantTurnStreamProjection(repository).committed(
                        command,
                        TurnWriteResult.from(command, UUID.randomUUID())
                ))
                .verifyComplete();

        ArgumentCaptor<AssistantEventPayload> payload = ArgumentCaptor.forClass(AssistantEventPayload.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> capturedDiagnostics = ArgumentCaptor.forClass(Map.class);
        verify(repository).append(
                any(), any(), anyString(), anyString(), payload.capture(),
                org.mockito.ArgumentMatchers.eq(true),
                org.mockito.ArgumentMatchers.eq(AssistantTurnOutcome.FAILED),
                capturedDiagnostics.capture()
        );
        assertThat(payload.getValue()).isInstanceOfSatisfying(
                AssistantEventPayload.Failed.class,
                failed -> {
                    assertThat(failed.error().code()).isEqualTo(AssistantErrorCode.INTEGRITY_FAILURE);
                    assertThat(failed.error().safeMessage()).isEqualTo("The selected source is unavailable.");
                    assertThat(failed.toString()).doesNotContain("SOURCE_FORBIDDEN");
                }
        );
        assertThat(capturedDiagnostics.getValue()).containsEntry("failureCode", "SOURCE_FORBIDDEN");
    }

    private AssistantEventJournalRepository repository() {
        AssistantEventJournalRepository repository = mock(AssistantEventJournalRepository.class);
        UUID journalId = turn().commandId();
        // Commands created below use independent turns, so answer findByCommand generically.
        when(repository.findByCommand(any(UUID.class))).thenAnswer(invocation -> {
            UUID commandId = invocation.getArgument(0);
            return Mono.just(new AssistantStreamCursor(commandId, commandId, -1, false));
        });
        when(repository.hasEventType(any(UUID.class), anyString())).thenReturn(Mono.just(false));
        when(repository.append(
                any(AssistantStreamCursor.class), any(UUID.class), anyString(), anyString(),
                any(AssistantEventPayload.class), any(Boolean.class), any(AssistantTurnOutcome.class)
        )).thenAnswer(invocation -> Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(),
                ((AssistantStreamCursor) invocation.getArgument(0)).streamId(),
                0,
                invocation.getArgument(3),
                "{}",
                invocation.getArgument(5)
        )));
        when(repository.append(
                any(AssistantStreamCursor.class), any(UUID.class), anyString(), anyString(),
                any(AssistantEventPayload.class), any(Boolean.class), any(AssistantTurnOutcome.class),
                org.mockito.ArgumentMatchers.<Map<String, Object>>any()
        )).thenAnswer(invocation -> Mono.just(new AssistantJournalEvent(
                UUID.randomUUID(),
                ((AssistantStreamCursor) invocation.getArgument(0)).streamId(),
                0,
                invocation.getArgument(3),
                "{}",
                invocation.getArgument(5)
        )));
        return repository;
    }

    private List<AssistantEventPayload> capturedPayloads(AssistantEventJournalRepository repository) {
        ArgumentCaptor<AssistantEventPayload> captor = ArgumentCaptor.forClass(AssistantEventPayload.class);
        verify(repository, org.mockito.Mockito.atLeastOnce()).append(
                any(), any(), anyString(), anyString(), captor.capture(), any(Boolean.class), any()
        );
        return captor.getAllValues();
    }

    private SaveTurnCommand conversation() {
        return conversation("durable answer");
    }

    private SaveTurnCommand conversation(String answer) {
        return SaveTurnCommand.conversation(
                turn(),
                UUID.randomUUID(),
                new AssistantPayload(
                        answer,
                        "final prompt",
                        new ModelUsage("gpt-test", null, null, 12, 100L),
                        List.of(Map.of("event", "quality_gate"))
                ),
                List.of()
        );
    }

    private SaveTurnCommand pendingApproval() {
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
        return SaveTurnCommand.runtime(
                turn,
                taskId,
                AssistantPayload.of("approval required"),
                correlation,
                List.of(),
                AgentRuntimeStatus.PENDING_APPROVAL
        );
    }

    private SaveTurnCommand blocked() {
        return SaveTurnCommand.conversation(
                turn(),
                UUID.randomUUID(),
                AssistantPayload.of("Запрос отклонён политикой безопасности."),
                List.of(),
                TurnOutcome.BLOCKED
        );
    }

    private AcceptedUserTurn turn() {
        UUID turnId = UUID.randomUUID();
        return new AcceptedUserTurn(
                UUID.randomUUID(),
                turnId,
                UUID.randomUUID(),
                turnId,
                "question",
                InteractionMode.AGENT,
                UUID.randomUUID(),
                null
        );
    }
}
