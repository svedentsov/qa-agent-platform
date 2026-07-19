package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunRecord;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeNativeRunStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeRecoveryOutcome;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptOperations;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeCheckpointResumeServiceTest {

    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private ConversationSessionService conversationSessionService;
    @Mock
    private AgentRuntimeTranscriptService transcriptService;
    @Mock
    private AgentRuntimeTranscriptOperations transcriptOperations;

    @Test
    void ownershipIsVerifiedBeforeNativeRunDetailsAreRead() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(
                taskId, MessageRole.ASSISTANT
        )).thenReturn(Mono.just(assistant(taskId, sessionId)));
        when(conversationSessionService.findAndVerifyOwnership(sessionId))
                .thenReturn(Mono.error(new AccessDeniedException("another owner")));

        StepVerifier.create(service().resume(taskId, "reviewer"))
                .expectError(AccessDeniedException.class)
                .verify();

        verifyNoInteractions(transcriptService, transcriptOperations);
    }

    @Test
    void legacyTraceCannotManufactureSuccessWhenDurableTranscriptIsDisabled() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        stubOwnedAssistant(taskId, sessionId);
        when(transcriptService.enabled()).thenReturn(false);

        StepVerifier.create(service().resume(taskId, "reviewer"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                    assertThat(((AgentRuntimeTranscriptException) error).code())
                            .isEqualTo(AgentRuntimeTranscriptFailureCode.TRANSCRIPT_DISABLED);
                })
                .verify();

        verify(transcriptService, never()).findRunsByTask(taskId);
        verifyNoInteractions(transcriptOperations);
    }

    @Test
    void exactDurableRunUsesTheFencedRecoveryCoordinatorWithoutSyntheticWriter() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeNativeRunRecord run = run(taskId, sessionId, AgentRuntimeNativeRunStatus.RUNNING);
        stubOwnedAssistant(taskId, sessionId);
        when(transcriptService.enabled()).thenReturn(true);
        when(transcriptService.findRunsByTask(taskId)).thenReturn(Flux.just(run));
        when(transcriptOperations.recoverOne(run.runId(), "reviewer"))
                .thenReturn(Mono.just(AgentRuntimeRecoveryOutcome.resumed(
                        run.runId(), AgentRuntimeStatus.COMPLETED
                )));

        StepVerifier.create(service().resume(taskId, " reviewer "))
                .assertNext(response -> {
                    assertThat(response.taskId()).isEqualTo(taskId);
                    assertThat(response.sessionId()).isEqualTo(sessionId);
                    assertThat(response.status()).isEqualTo("COMPLETED");
                    assertThat(response.answer()).contains("COMPLETED");
                    assertThat(response.marker()).isEqualTo("native-run:" + run.runId());
                    assertThat(response.resumed()).isTrue();
                })
                .verifyComplete();

        verify(transcriptOperations).recoverOne(run.runId(), "reviewer");
    }

    @Test
    void manualRecoveryRunCannotBePresentedAsResumed() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeNativeRunRecord run = run(
                taskId, sessionId, AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED
        );
        stubOwnedAssistant(taskId, sessionId);
        when(transcriptService.enabled()).thenReturn(true);
        when(transcriptService.findRunsByTask(taskId)).thenReturn(Flux.just(run));

        StepVerifier.create(service().resume(taskId, "reviewer"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                    assertThat(((AgentRuntimeTranscriptException) error).code())
                            .isEqualTo(AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED);
                })
                .verify();

        verifyNoInteractions(transcriptOperations);
    }

    @Test
    void multipleActiveRunsFailClosedInsteadOfChoosingOneByTimestamp() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        stubOwnedAssistant(taskId, sessionId);
        when(transcriptService.enabled()).thenReturn(true);
        when(transcriptService.findRunsByTask(taskId)).thenReturn(Flux.just(
                run(taskId, sessionId, AgentRuntimeNativeRunStatus.RUNNING),
                run(taskId, sessionId, AgentRuntimeNativeRunStatus.RESUME_PENDING)
        ));

        StepVerifier.create(service().resume(taskId, "reviewer"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimeTranscriptException.class);
                    assertThat(((AgentRuntimeTranscriptException) error).code())
                            .isEqualTo(AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT);
                })
                .verify();

        verifyNoInteractions(transcriptOperations);
    }

    private void stubOwnedAssistant(UUID taskId, UUID sessionId) {
        when(chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(
                taskId, MessageRole.ASSISTANT
        )).thenReturn(Mono.just(assistant(taskId, sessionId)));
        when(conversationSessionService.findAndVerifyOwnership(sessionId))
                .thenReturn(Mono.just(ChatSession.builder()
                        .sessionId(sessionId)
                        .userName("qa-user")
                        .build()));
    }

    private ChatMessage assistant(UUID taskId, UUID sessionId) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .taskId(taskId)
                .role(MessageRole.ASSISTANT)
                .content("compatibility checkpoint read model")
                .createdAt(OffsetDateTime.now())
                .build();
    }

    private AgentRuntimeNativeRunRecord run(
            UUID taskId,
            UUID sessionId,
            AgentRuntimeNativeRunStatus status
    ) {
        Instant now = Instant.parse("2026-07-11T08:00:00Z");
        return new AgentRuntimeNativeRunRecord(
                UUID.randomUUID(),
                sessionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                taskId,
                status,
                "DEFAULT",
                "a".repeat(64),
                "{}",
                "b".repeat(64),
                1,
                0,
                0,
                null,
                status == AgentRuntimeNativeRunStatus.RECOVERY_ACTION_REQUIRED
                        ? AgentRuntimeTranscriptFailureCode.RECOVERY_ACTION_REQUIRED.name()
                        : null,
                null,
                null,
                null,
                now,
                now,
                status.terminal() ? now : null,
                0
        );
    }

    private AgentRuntimeCheckpointResumeService service() {
        return new AgentRuntimeCheckpointResumeService(
                chatMessageRepository,
                conversationSessionService,
                transcriptService,
                transcriptOperations
        );
    }
}
