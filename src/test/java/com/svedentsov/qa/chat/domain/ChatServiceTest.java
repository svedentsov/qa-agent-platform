package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.shared.config.properties.AppProperties;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatServiceTest {

    private LlmClient llmClient;
    private ChatService chatService;

    @BeforeEach
    void setUp() {
        llmClient = mock(LlmClient.class);
        AppProperties appProperties = mock(AppProperties.class);
        when(appProperties.chat()).thenReturn(new AppProperties.Chat(
                new AppProperties.Chat.History(10),
                2048
        ));
        chatService = new ChatService(llmClient, appProperties);
    }

    @Test
    void fullResponseStreamUsesConfiguredOutputTokenLimit() {
        Prompt prompt = new Prompt("Generate a bounded response");
        when(llmClient.streamChatResponse(
                prompt,
                ModelCapability.BALANCED,
                true,
                "test-model",
                2048
        )).thenReturn(Flux.empty());

        chatService.processChatRequestStreamFullResponse(prompt, "test-model");

        verify(llmClient).streamChatResponse(
                prompt,
                ModelCapability.BALANCED,
                true,
                "test-model",
                2048
        );
    }
}
