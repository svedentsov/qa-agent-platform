package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.chat.api.dto.ChatMessageDto;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.assistant.contract.AssistantConversationPort;
import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.monitoring.domain.RagAuditLogRepository;
import com.svedentsov.qa.monitoring.model.RagAuditLog;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatSessionServiceDurableCitationTest {

    @Test
    void createChatReturnsTheDatabaseOwnedDefaultBranchImmediately() {
        ChatSessionRepository sessions = mock(ChatSessionRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        AssistantConversationPort conversation = mock(AssistantConversationPort.class);
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        ChatSession persisted = ChatSession.builder()
                .sessionId(sessionId)
                .userName("owner")
                .chatName("Новый чат 1")
                .sortOrder(0)
                .build();
        when(security.getCurrentUsername()).thenReturn(Mono.just("owner"));
        when(sessions.findByUserNameOrderByActivityDesc("owner")).thenReturn(Flux.empty());
        when(sessions.findMaxSortOrder("owner")).thenReturn(Mono.empty());
        when(sessions.save(any(ChatSession.class))).thenReturn(Mono.just(persisted));
        when(conversation.resolveActiveBranch(sessionId, "owner"))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Mono.just(branchId)));
        ChatSessionService service = new ChatSessionService(
                sessions,
                mock(ChatMessageRepository.class),
                mock(RagAuditLogRepository.class),
                mock(AppProperties.class),
                mock(TaskLifecycleService.class),
                security,
                conversation
        );

        StepVerifier.create(service.createNewChat())
                .assertNext(created -> {
                    assertThat(created.getSessionId()).isEqualTo(sessionId);
                    assertThat(created.getActiveBranchId()).isEqualTo(branchId);
                })
                .verifyComplete();

        verify(conversation).resolveActiveBranch(sessionId, "owner");
    }

    @Test
    void failedDefaultBranchCreationRemovesTheJustCreatedChat() {
        ChatSessionRepository sessions = mock(ChatSessionRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        AssistantConversationPort conversation = mock(AssistantConversationPort.class);
        UUID sessionId = UUID.randomUUID();
        ChatSession persisted = ChatSession.builder()
                .sessionId(sessionId)
                .userName("owner")
                .chatName("New chat 1")
                .sortOrder(0)
                .build();
        when(security.getCurrentUsername()).thenReturn(Mono.just("owner"));
        when(sessions.findByUserNameOrderByActivityDesc("owner")).thenReturn(Flux.empty());
        when(sessions.findMaxSortOrder("owner")).thenReturn(Mono.empty());
        when(sessions.save(any(ChatSession.class))).thenReturn(Mono.just(persisted));
        when(conversation.resolveActiveBranch(sessionId, "owner"))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Mono.error(new IllegalStateException("branch failed"))));
        when(sessions.deleteById(sessionId)).thenReturn(Mono.empty());
        ChatSessionService service = new ChatSessionService(
                sessions,
                mock(ChatMessageRepository.class),
                mock(RagAuditLogRepository.class),
                mock(AppProperties.class),
                mock(TaskLifecycleService.class),
                security,
                conversation
        );

        StepVerifier.create(service.createNewChat())
                .expectErrorMessage("branch failed")
                .verify();

        verify(sessions).deleteById(sessionId);
    }

    @Test
    void reloadBatchUsesDurableAgentCitationsAndKeepsChatLegacyFallback() {
        ChatSessionRepository sessions = mock(ChatSessionRepository.class);
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        RagAuditLogRepository audits = mock(RagAuditLogRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        AssistantConversationPort conversation = mock(AssistantConversationPort.class);
        ChatSessionService service = new ChatSessionService(
                sessions,
                messages,
                audits,
                mock(AppProperties.class),
                mock(TaskLifecycleService.class),
                security,
                conversation
        );
        UUID sessionId = UUID.randomUUID();
        UUID agentMessageId = UUID.randomUUID();
        UUID unlinkedAgentMessageId = UUID.randomUUID();
        UUID chatMessageId = UUID.randomUUID();
        UUID agentTaskId = UUID.randomUUID();
        UUID unlinkedAgentTaskId = UUID.randomUUID();
        UUID chatTaskId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        ChatMessage agent = message(
                agentMessageId, sessionId, agentTaskId, AssistantInteractionMode.AGENT, now
        );
        ChatMessage unlinkedAgent = message(
                unlinkedAgentMessageId, sessionId, unlinkedAgentTaskId, AssistantInteractionMode.AGENT,
                now.plusSeconds(1)
        );
        ChatMessage chat = message(
                chatMessageId, sessionId, chatTaskId, AssistantInteractionMode.CHAT, now.plusSeconds(2)
        );
        SourceCitation decoy = new SourceCitation(
                "legacy-decoy.txt", "legacy decoy", Map.of("legacy", true), "decoy", 0.1f
        );
        AssistantEvidenceCitation durable = new AssistantEvidenceCitation(
                UUID.randomUUID(), agentMessageId, 0, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "canonical", "a".repeat(64), "canonical excerpt",
                "canonical.txt", 0.95d
        );

        when(security.getCurrentUsername()).thenReturn(Mono.just("owner"));
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("owner")
                .build()));
        when(messages.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(chat, unlinkedAgent, agent));
        when(audits.findByTaskIdIn(anyList())).thenReturn(Flux.just(
                audit(agentTaskId, decoy),
                audit(unlinkedAgentTaskId, decoy),
                audit(chatTaskId, decoy)
        ));
        when(conversation.citationsForMessages(List.of(
                agentMessageId,
                unlinkedAgentMessageId,
                chatMessageId
        ))).thenReturn(JdkFlowAdapter.publisherToFlowPublisher(Flux.just(durable)));

        StepVerifier.create(service.getMessagesForSessionPaged(sessionId, null, 20).collectList())
                .assertNext(history -> {
                    assertThat(history).hasSize(3);
                    ChatMessageDto agentDto = history.get(0);
                    assertThat(agentDto.sourceCitations()).singleElement().satisfies(citation -> {
                        assertThat(citation.sourceName()).isEqualTo("canonical.txt");
                        assertThat(citation.metadata())
                                .containsEntry("provenance", "EVIDENCE_LEDGER")
                                .containsEntry("evidenceId", durable.evidenceId().toString());
                    });
                    assertThat(history.get(1).sourceCitations()).isEmpty();
                    assertThat(history.get(2).sourceCitations()).containsExactly(decoy);
                })
                .verifyComplete();

        verify(conversation).citationsForMessages(List.of(
                agentMessageId,
                unlinkedAgentMessageId,
                chatMessageId
        ));
    }

    @Test
    void reloadAddsOnlyImmediateAssistantSiblingsForVisibleActiveTurns() {
        ChatSessionRepository sessions = mock(ChatSessionRepository.class);
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        RagAuditLogRepository audits = mock(RagAuditLogRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        AssistantConversationPort conversation = mock(AssistantConversationPort.class);
        ChatSessionService service = new ChatSessionService(
                sessions,
                messages,
                audits,
                mock(AppProperties.class),
                mock(TaskLifecycleService.class),
                security,
                conversation
        );
        UUID sessionId = UUID.randomUUID();
        UUID userTurnId = UUID.randomUUID();
        UUID activeAssistantId = UUID.randomUUID();
        UUID inactiveSiblingId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        ChatMessage userTurn = ChatMessage.builder()
                .id(userTurnId)
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content("question")
                .createdAt(now)
                .build();
        ChatMessage activeAssistant = branchAnswer(
                activeAssistantId, sessionId, userTurnId, "active", now.plusSeconds(2)
        );
        ChatMessage inactiveSibling = branchAnswer(
                inactiveSiblingId, sessionId, userTurnId, "sibling", now.plusSeconds(1)
        );

        when(security.getCurrentUsername()).thenReturn(Mono.just("owner"));
        when(sessions.findById(sessionId)).thenReturn(Mono.just(ChatSession.builder()
                .sessionId(sessionId)
                .userName("owner")
                .build()));
        when(messages.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(activeAssistant, userTurn));
        when(messages.findBySessionIdAndParentIdIn(eq(sessionId), eq(List.of(userTurnId))))
                .thenReturn(Flux.just(inactiveSibling, activeAssistant));
        when(conversation.citationsForMessages(List.of(inactiveSiblingId, activeAssistantId)))
                .thenReturn(JdkFlowAdapter.publisherToFlowPublisher(
                        Flux.<AssistantEvidenceCitation>empty()
                ));

        StepVerifier.create(service.getMessagesForSessionPaged(sessionId, null, 20).collectList())
                .assertNext(history -> {
                    assertThat(history).extracting(ChatMessageDto::id)
                            .containsExactly(userTurnId, inactiveSiblingId, activeAssistantId);
                    assertThat(history).filteredOn(message -> message.role() == MessageRole.ASSISTANT)
                            .extracting(ChatMessageDto::parentId)
                            .containsOnly(userTurnId);
                })
                .verifyComplete();

        verify(messages).findBySessionIdAndParentIdIn(sessionId, List.of(userTurnId));
    }

    private static ChatMessage message(
            UUID id,
            UUID sessionId,
            UUID taskId,
            AssistantInteractionMode mode,
            OffsetDateTime createdAt
    ) {
        return ChatMessage.builder()
                .id(id)
                .sessionId(sessionId)
                .taskId(taskId)
                .role(MessageRole.ASSISTANT)
                .content("answer")
                .interactionMode(mode)
                .createdAt(createdAt)
                .build();
    }

    private static RagAuditLog audit(UUID taskId, SourceCitation citation) {
        return RagAuditLog.builder()
                .id(UUID.randomUUID())
                .taskId(taskId)
                .requestId(UUID.randomUUID().toString())
                .originalQuery("query")
                .sourceCitations(List.of(citation))
                .build();
    }

    private static ChatMessage branchAnswer(
            UUID id,
            UUID sessionId,
            UUID parentId,
            String content,
            OffsetDateTime createdAt
    ) {
        return ChatMessage.builder()
                .id(id)
                .sessionId(sessionId)
                .parentId(parentId)
                .role(MessageRole.ASSISTANT)
                .content(content)
                .interactionMode(AssistantInteractionMode.AGENT)
                .createdAt(createdAt)
                .build();
    }
}
