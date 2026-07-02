package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.chat.mappers.ChatHistoryMapper;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.prompt.application.service.PromptUserResolver;
import com.svedentsov.qa.prompt.application.service.UserPromptService;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DialogManagerTest {

    private ChatSessionService chatSessionService;
    private ChatMessageRepository chatMessageRepository;
    private FileMetadataRepository fileMetadataRepository;
    private KnowledgePageRepository knowledgePageRepository;
    private DialogManager dialogManager;
    private final List<ChatMessage> savedMessages = new ArrayList<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ChatHistoryService chatHistoryService = mock(ChatHistoryService.class);
        chatSessionService = mock(ChatSessionService.class);
        chatMessageRepository = mock(ChatMessageRepository.class);
        AppProperties appProperties = mock(AppProperties.class);
        fileMetadataRepository = mock(FileMetadataRepository.class);
        knowledgePageRepository = mock(KnowledgePageRepository.class);
        UserPromptService userPromptService = mock(UserPromptService.class);
        PromptUserResolver promptUserResolver = mock(PromptUserResolver.class);
        ObjectProvider<AgentSessionMemoryVectorService> memoryProvider = mock(ObjectProvider.class);
        ObjectProvider<AgentRuntimeTrajectoryService> trajectoryProvider = mock(ObjectProvider.class);

        when(fileMetadataRepository.findAllById(any(Iterable.class))).thenReturn(Flux.empty());
        when(knowledgePageRepository.findAllById(any(Iterable.class))).thenReturn(Flux.empty());
        when(memoryProvider.getIfAvailable()).thenReturn(null);
        when(trajectoryProvider.getIfAvailable()).thenReturn(null);
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            if (message.getId() == null) {
                message.setId(UUID.randomUUID());
            }
            savedMessages.add(message);
            return Mono.just(message);
        });

        dialogManager = new DialogManager(
                chatHistoryService,
                chatSessionService,
                chatMessageRepository,
                appProperties,
                new ChatHistoryMapper(),
                fileMetadataRepository,
                knowledgePageRepository,
                userPromptService,
                promptUserResolver,
                new ObjectMapper(),
                memoryProvider,
                trajectoryProvider
        );
    }

    @Test
    void saveTurnReusesMatchingUserMessageWhenParentIsMissing() {
        UUID sessionId = UUID.randomUUID();
        UUID staleParentId = UUID.randomUUID();
        UUID persistedUserId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("svedentsov@gmail.com")
                .chatName("Test")
                .build();
        ChatMessage persistedUser = ChatMessage.builder()
                .id(persistedUserId)
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content("retry user text")
                .build();

        when(chatSessionService.findAndVerifyOwnership(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findById(staleParentId)).thenReturn(Mono.empty());
        when(chatMessageRepository.findTopBySessionIdAndRoleAndContentOrderByCreatedAtDesc(
                sessionId,
                MessageRole.USER,
                "retry user text"
        )).thenReturn(Mono.just(persistedUser));
        when(chatSessionService.setActiveBranch(any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        "retry user text",
                        "assistant answer",
                        taskId,
                        null,
                        staleParentId,
                        List.of(),
                        List.of(),
                        List.of(),
                        InteractionMode.AGENT,
                        List.of()
                ))
                .verifyComplete();

        assertThat(savedMessages).hasSize(1);
        ChatMessage assistant = savedMessages.get(0);
        assertThat(assistant.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(assistant.getParentId()).isEqualTo(persistedUserId);
    }

    @Test
    void saveTurnCreatesReplacementUserMessageWhenParentIsMissing() {
        UUID sessionId = UUID.randomUUID();
        UUID staleParentId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("svedentsov@gmail.com")
                .chatName("Test")
                .build();

        when(chatSessionService.findAndVerifyOwnership(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findById(staleParentId)).thenReturn(Mono.empty());
        when(chatMessageRepository.findTopBySessionIdAndRoleAndContentOrderByCreatedAtDesc(
                sessionId,
                MessageRole.USER,
                "retry user text"
        )).thenReturn(Mono.empty());
        when(chatSessionService.setActiveBranch(any(), any(), any())).thenReturn(Mono.empty());

        StepVerifier.create(dialogManager.saveTurnWithWorkflowTrace(
                        session,
                        "retry user text",
                        "assistant answer",
                        taskId,
                        null,
                        staleParentId,
                        List.of(),
                        List.of(),
                        List.of(),
                        InteractionMode.AGENT,
                        List.of()
                ))
                .verifyComplete();

        assertThat(savedMessages).hasSize(2);
        ChatMessage replacementUser = savedMessages.get(0);
        ChatMessage assistant = savedMessages.get(1);
        assertThat(replacementUser.getRole()).isEqualTo(MessageRole.USER);
        assertThat(replacementUser.getParentId()).isNull();
        assertThat(replacementUser.getSessionId()).isEqualTo(sessionId);
        assertThat(assistant.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(assistant.getParentId()).isEqualTo(replacementUser.getId());
        assertThat(assistant.getParentId()).isNotEqualTo(staleParentId);
    }
}
