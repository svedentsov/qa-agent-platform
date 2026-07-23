package com.svedentsov.qa.orchestration.conversation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantRuntimeStatus;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeAssistantPersistenceService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeSavedAssistant;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TurnWriterTest {

    @Mock private ConversationSessionService sessionService;
    @Mock private ChatSessionService chatSessionService;
    @Mock private ChatMessageRepository messageRepository;
    @Mock private AgentRuntimeAssistantPersistenceService runtimePersistenceService;
    @Mock private ConversationJournal conversationJournal;
    @Mock private ConversationStreamProjection streamProjection;

    private TurnWriter writer;
    private UUID sessionId;
    private UUID branchId;
    private UUID turnId;
    private UUID taskId;
    private AcceptedUserTurn acceptedTurn;

    @BeforeEach
    void setUp() {
        writer = new TurnWriter(
                sessionService,
                chatSessionService,
                messageRepository,
                new ChatHistoryMapper(),
                runtimePersistenceService,
                conversationJournal,
                streamProjection,
                new ObjectMapper()
        );
        sessionId = UUID.randomUUID();
        branchId = UUID.randomUUID();
        turnId = UUID.randomUUID();
        taskId = UUID.randomUUID();
        acceptedTurn = new AcceptedUserTurn(
                sessionId,
                turnId,
                branchId,
                turnId,
                "analyze release risk",
                InteractionMode.AGENT
        );
    }

    @Test
    void commitsOrdinaryAssistantWithCoordinatesMetricsAndCitations() {
        successfulOwnership();
        SourceCitation citation = new SourceCitation(
                "requirements.md", "release must be reversible", Map.of(), "chunk-1", 0.91f
        );
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                new AssistantPayload(
                        "Risk is high until rollback is verified.",
                        "final prompt",
                        new ModelUsage("gpt-test", null, null, 42, 125L),
                        List.of(Map.of("event", "quality_gate"))
                ),
                List.of(citation)
        );
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(UUID.randomUUID());
            return Mono.just(message);
        });

        StepVerifier.create(writer.save(command))
                .assertNext(result -> {
                    assertThat(result.sessionId()).isEqualTo(sessionId);
                    assertThat(result.branchId()).isEqualTo(branchId);
                    assertThat(result.turnId()).isEqualTo(turnId);
                    assertThat(result.sourceCitations()).containsExactly(citation);
                })
                .verifyComplete();

        ArgumentCaptor<ChatMessage> message = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(message.capture());
        assertThat(message.getValue().getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(message.getValue().getParentId()).isEqualTo(turnId);
        assertThat(message.getValue().getBranchId()).isEqualTo(branchId);
        assertThat(message.getValue().getTurnId()).isEqualTo(turnId);
        assertThat(message.getValue().getModelName()).isEqualTo("gpt-test");
        assertThat(message.getValue().getTotalTokens()).isEqualTo(42);
        assertThat(message.getValue().getDurationMs()).isEqualTo(125L);
        assertThat(message.getValue().getSourceCitations()).containsExactly(citation);
        assertThat(message.getValue().getWorkflowTrace().asString()).contains("quality_gate");
        verify(runtimePersistenceService, never()).save(any(), any(), any());
    }

    @Test
    void runtimeCommitUsesOnlyEvidencePersistenceAndReturnsCommittedCitationProjection() {
        successfulOwnership();
        UUID evidenceId = UUID.randomUUID();
        SourceCitation committed = new SourceCitation(
                "test-run.xml", "failure in checkout test", Map.of(), "evidence-1", 1.0f
        );
        AgentRuntimeCorrelationIds correlation = correlation();
        SaveTurnCommand command = SaveTurnCommand.runtime(
                acceptedTurn,
                taskId,
                AssistantPayload.of("Checkout regression is confirmed."),
                correlation,
                List.of(evidenceId),
                AgentRuntimeStatus.COMPLETED
        );
        when(runtimePersistenceService.save(
                any(ChatMessage.class), eq(correlation), eq(List.of(evidenceId))
        )).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(UUID.randomUUID());
            return Mono.just(new AgentRuntimeSavedAssistant(
                    message,
                    List.of(),
                    List.of(committed)
            ));
        });

        StepVerifier.create(writer.save(command))
                .assertNext(result -> {
                    assertThat(result.commitMode()).isInstanceOf(TurnCommitMode.Runtime.class);
                    assertThat(result.sourceCitations()).containsExactly(committed);
                })
                .verifyComplete();

        ArgumentCaptor<ChatMessage> message = ArgumentCaptor.forClass(ChatMessage.class);
        verify(runtimePersistenceService).save(
                message.capture(), eq(correlation), eq(List.of(evidenceId))
        );
        assertThat(message.getValue().getRuntimeStatus()).isEqualTo(AssistantRuntimeStatus.COMPLETED);
        assertThat(message.getValue().getSourceCitations()).isNull();
        verify(messageRepository, never()).save(any());
    }

    @Test
    void cancelledConversationPersistsExplicitAssistantRuntimeStatus() {
        successfulOwnership();
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                AssistantPayload.of("partial answer"),
                List.of(),
                TurnOutcome.CANCELLED
        );
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(UUID.randomUUID());
            return Mono.just(message);
        });

        StepVerifier.create(writer.save(command))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<ChatMessage> message = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(message.capture());
        assertThat(message.getValue().getRuntimeStatus()).isEqualTo(AssistantRuntimeStatus.CANCELLED);
    }

    @Test
    void failedConversationPersistsCanonicalAssistantRuntimeStatus() {
        successfulOwnership();
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                AssistantPayload.of("The selected source is unavailable."),
                List.of(),
                TurnOutcome.FAILED
        );
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(UUID.randomUUID());
            return Mono.just(message);
        });

        StepVerifier.create(writer.save(command))
                .expectNextCount(1)
                .verifyComplete();

        ArgumentCaptor<ChatMessage> message = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(message.capture());
        assertThat(message.getValue().getRuntimeStatus()).isEqualTo(AssistantRuntimeStatus.FAILED);
    }

    @Test
    void ownershipFailurePreventsEveryAssistantWrite() {
        when(sessionService.findAndVerifyOwnership(sessionId))
                .thenReturn(Mono.error(new IllegalStateException("not owned")));
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                AssistantPayload.of("must not persist"),
                List.of()
        );

        StepVerifier.create(writer.save(command))
                .expectErrorMessage("not owned")
                .verify();

        verify(messageRepository, never()).save(any());
        verify(runtimePersistenceService, never()).save(any(), any(), any());
        verify(chatSessionService, never()).recordAssistantBranchCompatibility(any(), any(), any());
    }

    @Test
    void journalFailurePreventsAssistantCommitFromBeingReportedOrProjected() {
        successfulOwnership();
        SaveTurnCommand command = SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                AssistantPayload.of("durable answer"),
                List.of()
        );
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(UUID.randomUUID());
            return Mono.just(message);
        });
        when(conversationJournal.committed(
                eq(command), any(TurnWriteResult.class), eq("qa-user")
        )).thenReturn(Mono.error(new IllegalStateException("journal unavailable")));

        StepVerifier.create(writer.save(command))
                .expectErrorMessage("journal unavailable")
                .verify();

        verify(chatSessionService, never()).recordAssistantBranchCompatibility(any(), any(), any());
    }

    private AgentRuntimeCorrelationIds correlation() {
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

    private void successfulOwnership() {
        when(sessionService.findAndVerifyOwnership(sessionId))
                .thenReturn(Mono.just(ChatSession.builder()
                        .sessionId(sessionId)
                        .userName("qa-user")
                        .build()));
        org.mockito.Mockito.lenient().when(conversationJournal.committed(
                any(SaveTurnCommand.class), any(TurnWriteResult.class), eq("qa-user")
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(streamProjection.committed(
                any(SaveTurnCommand.class), any(TurnWriteResult.class)
        )).thenReturn(Mono.empty());
        org.mockito.Mockito.lenient().when(chatSessionService.recordAssistantBranchCompatibility(
                eq(sessionId), eq(turnId), any(UUID.class)
        )).thenReturn(Mono.empty());
    }
}
