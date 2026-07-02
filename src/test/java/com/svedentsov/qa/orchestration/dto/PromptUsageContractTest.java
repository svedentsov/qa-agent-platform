package com.svedentsov.qa.orchestration.dto;

import com.svedentsov.qa.chat.api.dto.ChatMessageDto;
import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.prompt.application.mapper.UserPromptMapper;
import com.svedentsov.qa.prompt.application.service.UserPromptService;
import com.svedentsov.qa.prompt.domain.entity.UserPrompt;
import com.svedentsov.qa.prompt.domain.repository.PromptCategoryRepository;
import com.svedentsov.qa.prompt.domain.repository.UserPromptRepository;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PromptUsageContractTest {

    @Test
    void universalRequestKeepsPromptUsagesAcrossChatAndRagAdapters() {
        PromptUsageDto usage = usage();
        UniversalRequest request = new UniversalRequest(
                "hello",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                List.of(usage),
                null,
                "llama3.1:8b",
                null
        );

        ChatRequest chatRequest = request.toChatRequest();

        assertEquals(List.of(usage), chatRequest.promptUsages());
        assertEquals("llama3.1:8b", chatRequest.modelName());
        assertEquals(List.of(usage), chatRequest.toUniversalRequest().promptUsages());
        assertEquals(List.of(usage), request.toRagQueryRequest().promptUsages());
        assertEquals("llama3.1:8b", request.toRagQueryRequest().modelName());
    }

    @Test
    void universalRequestKeepsInteractionModeAcrossChatAdapter() {
        UniversalRequest request = new UniversalRequest(
                "hello",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null,
                null,
                null,
                InteractionMode.AGENT
        );

        ChatRequest chatRequest = request.toChatRequest();

        assertEquals(InteractionMode.AGENT, chatRequest.mode());
        assertEquals(InteractionMode.AGENT, chatRequest.toUniversalRequest().mode());
    }

    @Test
    void chatMessageDtoExposesPromptUsagesFromEntity() {
        PromptUsageDto usage = usage();
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.USER)
                .content("hello")
                .promptUsages(List.of(usage))
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertEquals(List.of(usage), dto.promptUsages());
    }

    @Test
    void chatMessageDtoExposesInteractionModeFromEntity() {
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(MessageRole.USER)
                .content("hello")
                .interactionMode(InteractionMode.AGENT)
                .build();

        ChatMessageDto dto = ChatMessageDto.fromEntity(message);

        assertEquals(InteractionMode.AGENT, dto.interactionMode());
    }

    @Test
    void promptUsageCounterIncrementsOnce() {
        UUID promptId = UUID.randomUUID();
        UserPrompt prompt = UserPrompt.builder()
                .id(promptId)
                .userId("qa-user")
                .name("Prompt")
                .content("Content")
                .usageCount(2L)
                .build();
        UserPromptRepository promptRepository = mock(UserPromptRepository.class);
        PromptCategoryRepository categoryRepository = mock(PromptCategoryRepository.class);
        UserPromptMapper mapper = mock(UserPromptMapper.class);
        UserPromptService service = new UserPromptService(promptRepository, categoryRepository, mapper);

        when(promptRepository.findReadableByIdAndUserId(promptId, "qa-user")).thenReturn(Mono.just(prompt));
        when(promptRepository.save(any(UserPrompt.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.incrementUsage(promptId, "qa-user"))
                .verifyComplete();

        assertEquals(3L, prompt.getUsageCount());
    }

    @Test
    void directChatAndRagRequestsSnapshotListInputs() {
        PromptUsageDto usage = usage();
        List<PromptUsageDto> chatPromptUsages = new ArrayList<>(List.of(usage));
        List<AgentInvocationDto> agentMentions = new ArrayList<>(List.of(agent("agent-1")));
        ChatRequest chatRequest = new ChatRequest(
                "hello",
                UUID.randomUUID(),
                null,
                chatPromptUsages,
                agentMentions,
                "llama3.1:8b",
                InteractionMode.AGENT
        );
        chatPromptUsages.add(usage());
        agentMentions.add(agent("late-agent"));

        assertEquals(List.of(usage), chatRequest.promptUsages());
        assertEquals(List.of(agent("agent-1")), chatRequest.agentMentions());
        assertThrows(UnsupportedOperationException.class, () -> chatRequest.promptUsages().add(usage()));
        assertThrows(UnsupportedOperationException.class, () -> chatRequest.agentMentions().add(agent("mutation")));

        UUID fileId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        List<UUID> fileIds = new ArrayList<>(List.of(fileId));
        List<UUID> knowledgePageIds = new ArrayList<>(List.of(knowledgePageId));
        List<PromptUsageDto> ragPromptUsages = new ArrayList<>(List.of(usage));
        RagQueryRequest ragRequest = new RagQueryRequest(
                "hello",
                UUID.randomUUID(),
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                ragPromptUsages,
                "llama3.1:8b"
        );
        fileIds.add(UUID.randomUUID());
        knowledgePageIds.add(UUID.randomUUID());
        ragPromptUsages.add(usage());

        assertEquals(List.of(fileId), ragRequest.fileIds());
        assertEquals(List.of(knowledgePageId), ragRequest.knowledgePageIds());
        assertEquals(List.of(usage), ragRequest.promptUsages());
        assertThrows(UnsupportedOperationException.class, () -> ragRequest.fileIds().add(UUID.randomUUID()));
        assertThrows(UnsupportedOperationException.class, () -> ragRequest.knowledgePageIds().add(UUID.randomUUID()));
        assertThrows(UnsupportedOperationException.class, () -> ragRequest.promptUsages().add(usage()));
    }

    private static PromptUsageDto usage() {
        UUID promptId = UUID.randomUUID();
        Map<String, Object> variables = Map.of("target", "chat");
        PromptUsageDto usage = new PromptUsageDto(promptId, "Helper", variables, "abc123", "insert");
        assertEquals(variables, usage.variables());
        assertNotSame(variables, usage.variables());
        return usage;
    }

    private static AgentInvocationDto agent(String id) {
        return new AgentInvocationDto(
                id,
                id,
                null,
                null,
                null,
                List.of(),
                List.of(),
                true
        );
    }
}
