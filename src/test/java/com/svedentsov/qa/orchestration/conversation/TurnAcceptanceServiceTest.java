package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.branch.AgentChatBranchService;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceBindingService;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class TurnAcceptanceServiceTest {

    @Mock private ConversationSessionService sessionService;
    @Mock private ConversationAttachmentResolver attachmentResolver;
    @Mock private ChatMessageRepository messageRepository;
    @Mock private PromptUsageRecorder promptUsageRecorder;
    @Mock private AgentChatBranchService branchService;
    @Mock private AcceptedTurnSourceBindingService sourceBindingService;
    @Mock private ConversationJournal conversationJournal;

    private TurnAcceptanceService service;
    private UUID sessionId;
    private UUID branchId;
    private ChatSession session;

    @BeforeEach
    void setUp() {
        service = new TurnAcceptanceService(
                sessionService,
                attachmentResolver,
                messageRepository,
                new ChatHistoryMapper(),
                promptUsageRecorder,
                branchService,
                sourceBindingService,
                conversationJournal
        );
        sessionId = UUID.randomUUID();
        branchId = UUID.randomUUID();
        session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .build();
        when(sessionService.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        lenient().when(attachmentResolver.resolve(List.of(), List.of())).thenReturn(Mono.just(List.of()));
        lenient().when(sourceBindingService.bindAcceptedTurn(
                eq(sessionId),
                any(UUID.class),
                any(UUID.class),
                eq(List.of()),
                eq(List.of()),
                any(String.class),
                eq(AssistantInteractionMode.AGENT)
        )).thenReturn(Mono.just(AcceptedTurnSourceContext.empty(false)));
        lenient().when(conversationJournal.accepted(any(AcceptedUserTurn.class), eq("qa-user")))
                .thenReturn(Mono.empty());
    }

    @Test
    void insertsUserAndRecordsUsageOnlyAfterNewDurableTurn() {
        UUID clientTurnId = UUID.randomUUID();
        AcceptTurnCommand command = command(clientTurnId, null, "inspect failed API test");
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(promptUsageRecorder.recordForNewTurn(List.of())).thenReturn(Mono.empty());

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> {
                    assertThat(turn.sessionId()).isEqualTo(sessionId);
                    assertThat(turn.userMessageId()).isEqualTo(clientTurnId);
                    assertThat(turn.turnId()).isEqualTo(clientTurnId);
                    assertThat(turn.branchId()).isEqualTo(branchId);
                    assertThat(turn.userContent()).isEqualTo(command.userContent());
                    assertThat(turn.commandId()).isEqualTo(clientTurnId);
                })
                .verifyComplete();

        verify(promptUsageRecorder).recordForNewTurn(List.of());
        verify(sourceBindingService).bindAcceptedTurn(
                sessionId,
                branchId,
                clientTurnId,
                List.of(),
                List.of(),
                command.userContent(),
                command.interactionMode()
        );
        verify(conversationJournal).accepted(any(AcceptedUserTurn.class), eq("qa-user"));
    }

    @Test
    void persistsNewUserTurnAndPrefersCanonicalRegistryFailureOverMissingLegacyProjection() {
        UUID clientTurnId = UUID.randomUUID();
        UUID foreignPageId = UUID.randomUUID();
        AcceptTurnCommand command = new AcceptTurnCommand(
                sessionId,
                clientTurnId,
                null,
                "return the selected knowledge page",
                List.of(),
                List.of(foreignPageId),
                List.of(),
                InteractionMode.AGENT
        );
        when(attachmentResolver.resolve(List.of(), List.of(foreignPageId))).thenReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_NOT_FOUND, foreignPageId)
        ));
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(promptUsageRecorder.recordForNewTurn(List.of())).thenReturn(Mono.empty());
        when(sourceBindingService.bindAcceptedTurn(
                sessionId,
                branchId,
                clientTurnId,
                List.of(),
                List.of(foreignPageId),
                command.userContent(),
                command.interactionMode()
        )).thenReturn(Mono.just(AcceptedTurnSourceContext.rejected(
                List.of(),
                List.of(foreignPageId),
                new SourceResolutionException(SourceFailureCode.SOURCE_GONE, foreignPageId)
        )));

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> {
                    assertThat(turn.userMessageId()).isEqualTo(clientTurnId);
                    assertThat(turn.sourceContext().fileIds()).isEmpty();
                    assertThat(turn.sourceContext().knowledgePageIds()).containsExactly(foreignPageId);
                    assertThat(turn.sourceContext().registryApplied()).isTrue();
                    assertThat(turn.sourceContext().runtimeReadinessFailure())
                            .satisfies(error -> assertThat(error.internalCode())
                                    .isEqualTo(SourceFailureCode.SOURCE_GONE));
                })
                .verifyComplete();

        verify(messageRepository).save(org.mockito.ArgumentMatchers.argThat(message ->
                message.getId().equals(clientTurnId)
                        && message.getAttachments().isEmpty()
                        && message.getContent().equals(command.userContent())
        ));
        verify(sourceBindingService).bindAcceptedTurn(
                sessionId,
                branchId,
                clientTurnId,
                List.of(),
                List.of(foreignPageId),
                command.userContent(),
                command.interactionMode()
        );
        verify(conversationJournal).accepted(any(AcceptedUserTurn.class), eq("qa-user"));
    }

    @Test
    void keepsLegacyResolutionFailureWhenSourceRegistryIsDisabled() {
        UUID clientTurnId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        SourceResolutionException legacyFailure = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                pageId
        );
        AcceptTurnCommand command = new AcceptTurnCommand(
                sessionId,
                clientTurnId,
                null,
                "return the selected knowledge page",
                List.of(),
                List.of(pageId),
                List.of(),
                InteractionMode.AGENT
        );
        when(attachmentResolver.resolve(List.of(), List.of(pageId))).thenReturn(Mono.error(legacyFailure));
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(promptUsageRecorder.recordForNewTurn(List.of())).thenReturn(Mono.empty());
        when(sourceBindingService.bindAcceptedTurn(
                sessionId,
                branchId,
                clientTurnId,
                List.of(),
                List.of(pageId),
                command.userContent(),
                command.interactionMode()
        )).thenReturn(Mono.just(AcceptedTurnSourceContext.disabled(List.of(), List.of(pageId))));

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> assertThat(turn.sourceContext().runtimeReadinessFailure())
                        .isSameAs(legacyFailure))
                .verifyComplete();
    }

    @Test
    void exactClientRetryReusesTurnWithoutInsertOrUsageIncrement() {
        UUID clientTurnId = UUID.randomUUID();
        AcceptTurnCommand command = command(clientTurnId, null, "review flaky test");
        ChatMessage existing = user(clientTurnId, branchId, command.userContent());
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId)).thenReturn(Mono.just(existing));

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> assertThat(turn.userMessageId()).isEqualTo(clientTurnId))
                .verifyComplete();

        verify(messageRepository, never()).save(any());
        verify(promptUsageRecorder, never()).recordForNewTurn(any());
    }

    @Test
    void conflictingClientRetryFailsClosed() {
        UUID clientTurnId = UUID.randomUUID();
        AcceptTurnCommand command = command(clientTurnId, null, "expected content");
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId))
                .thenReturn(Mono.just(user(clientTurnId, branchId, "different content")));

        StepVerifier.create(service.accept(command))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("different accepted USER fingerprint"))
                .verify();

        verify(messageRepository, never()).save(any());
        verify(sourceBindingService, never()).bindAcceptedTurn(
                any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void concurrentInsertConflictReloadsExactWinnerWithoutDoubleUsage() {
        UUID clientTurnId = UUID.randomUUID();
        AcceptTurnCommand command = command(clientTurnId, null, "generate boundary tests");
        ChatMessage winner = user(clientTurnId, branchId, command.userContent());
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId))
                .thenReturn(Mono.empty(), Mono.just(winner));
        when(messageRepository.save(any(ChatMessage.class)))
                .thenReturn(Mono.error(new DataIntegrityViolationException("duplicate")));

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> assertThat(turn.userMessageId()).isEqualTo(clientTurnId))
                .verifyComplete();

        verify(promptUsageRecorder, never()).recordForNewTurn(any());
    }

    @Test
    void regenerationForksExactPersistedUserWithoutCreatingReplacement() {
        UUID userMessageId = UUID.randomUUID();
        UUID forkBranchId = UUID.randomUUID();
        ChatMessage parent = user(userMessageId, branchId, "regenerate this answer");
        AcceptTurnCommand command = command(UUID.randomUUID(), userMessageId, parent.getContent());
        when(messageRepository.findById(userMessageId)).thenReturn(Mono.just(parent));
        when(branchService.forkForRegeneration(sessionId, userMessageId, "qa-user"))
                .thenReturn(Mono.just(forkBranchId));

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> {
                    assertThat(turn.userMessageId()).isEqualTo(userMessageId);
                    assertThat(turn.turnId()).isEqualTo(userMessageId);
                    assertThat(turn.branchId()).isEqualTo(forkBranchId);
                    assertThat(turn.commandId()).isEqualTo(command.clientTurnId());
                })
                .verifyComplete();

        verify(messageRepository, never()).save(any());
        verify(promptUsageRecorder, never()).recordForNewTurn(any());
    }

    @Test
    void changedParentPromptCreatesExclusiveForkAndNewImmutableUserTurn() {
        UUID originalUserId = UUID.randomUUID();
        UUID editedUserId = UUID.randomUUID();
        UUID editedBranchId = UUID.randomUUID();
        ChatMessage original = user(originalUserId, branchId, "answer source A");
        AcceptTurnCommand command = command(editedUserId, originalUserId, "answer source B");
        when(messageRepository.findById(originalUserId)).thenReturn(Mono.just(original));
        when(messageRepository.findById(editedUserId)).thenReturn(Mono.empty());
        when(branchService.forkForEditedTurn(sessionId, originalUserId, "qa-user"))
                .thenReturn(Mono.just(editedBranchId));
        when(messageRepository.save(any(ChatMessage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(promptUsageRecorder.recordForNewTurn(List.of())).thenReturn(Mono.empty());

        StepVerifier.create(service.accept(command))
                .assertNext(turn -> {
                    assertThat(turn.userMessageId()).isEqualTo(editedUserId);
                    assertThat(turn.turnId()).isEqualTo(editedUserId);
                    assertThat(turn.branchId()).isEqualTo(editedBranchId);
                    assertThat(turn.userContent()).isEqualTo("answer source B");
                })
                .verifyComplete();

        verify(branchService).forkForEditedTurn(sessionId, originalUserId, "qa-user");
        verify(branchService, never()).forkForRegeneration(any(), any(), any());
        verify(messageRepository).save(org.mockito.ArgumentMatchers.argThat(message ->
                message.getId().equals(editedUserId)
                        && message.getBranchId().equals(editedBranchId)
                        && message.getContent().equals("answer source B")
        ));
        verify(promptUsageRecorder).recordForNewTurn(List.of());
    }

    @Test
    void journalFailureFailsTheAcceptanceTransactionClosed() {
        UUID clientTurnId = UUID.randomUUID();
        AcceptTurnCommand command = command(clientTurnId, null, "journal required");
        when(branchService.resolveActiveBranch(sessionId, "qa-user")).thenReturn(Mono.just(branchId));
        when(messageRepository.findById(clientTurnId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(promptUsageRecorder.recordForNewTurn(List.of())).thenReturn(Mono.empty());
        when(conversationJournal.accepted(any(AcceptedUserTurn.class), eq("qa-user")))
                .thenReturn(Mono.error(new IllegalStateException("journal unavailable")));

        StepVerifier.create(service.accept(command))
                .expectErrorMessage("journal unavailable")
                .verify();
    }

    private AcceptTurnCommand command(UUID clientTurnId, UUID parentId, String content) {
        return new AcceptTurnCommand(
                sessionId,
                clientTurnId,
                parentId,
                content,
                List.of(),
                List.of(),
                List.of(),
                InteractionMode.AGENT
        );
    }

    private ChatMessage user(UUID id, UUID branch, String content) {
        return ChatMessage.builder()
                .id(id)
                .sessionId(sessionId)
                .branchId(branch)
                .turnId(id)
                .role(MessageRole.USER)
                .content(content)
                .attachments(List.of())
                .promptUsages(List.of())
                .interactionMode(AssistantInteractionMode.AGENT)
                .createdAt(OffsetDateTime.now())
                .build();
    }
}
