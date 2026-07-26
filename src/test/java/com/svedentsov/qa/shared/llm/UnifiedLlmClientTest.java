package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.prompts.PromptService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class UnifiedLlmClientTest {

    private final LlmClient defaultLlmClient = mock(LlmClient.class);
    private final PromptService promptService = mock(PromptService.class);
    private final LlmRouterService llmRouterService = mock(LlmRouterService.class);
    private final OpenAiResponsesClient openAiResponsesClient = mock(OpenAiResponsesClient.class);
    private final UnifiedLlmClient client = new UnifiedLlmClient(
            defaultLlmClient,
            promptService,
            llmRouterService,
            openAiResponsesClient
    );

    @Test
    void callWithTokenUsageDelegatesToTypedUsageContract() {
        when(defaultLlmClient.callChatWithTokenUsage(any(Prompt.class), eq(ModelCapability.BALANCED)))
                .thenReturn(Mono.just(new LlmClient.TokenUsageResult("typed response", 7, 11, "local-model")));

        UnifiedLlmClient.TokenUsageResponse response = client
                .callWithTokenUsage("Use typed usage metadata", ModelCapability.BALANCED)
                .block();

        assertThat(response).isNotNull();
        assertThat(response.text()).isEqualTo("typed response");
        assertThat(response.promptTokens()).isEqualTo(7);
        assertThat(response.completionTokens()).isEqualTo(11);
        assertThat(response.totalTokens()).isEqualTo(18);
        assertThat(response.modelName()).isEqualTo("local-model");
        verify(defaultLlmClient).callChatWithTokenUsage(any(Prompt.class), eq(ModelCapability.BALANCED));
        verifyNoMoreInteractions(defaultLlmClient);
    }

    @Test
    void legacyClientAccessorIsNotExposed() {
        assertThat(Arrays.stream(UnifiedLlmClient.class.getDeclaredMethods()))
                .noneMatch(method -> method.getName().equals("getLegacyClient"));
    }

    @Test
    void forwardsOllamaModelOverrideToTypedClient() {
        when(defaultLlmClient.callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.FAST_RELIABLE),
                eq(true),
                eq(false),
                isNull(),
                eq("qwen3:30b")
        )).thenReturn(Mono.just(new LlmClient.TokenUsageResult("{}", 5, 3, "qwen3:30b")));

        UnifiedLlmClient.TokenUsageResponse response = client.callForJsonWithTokenUsage(
                "Plan with the configured model",
                ModelCapability.FAST_RELIABLE,
                new LlmRequestOptions(LlmProvider.OLLAMA, "qwen3:30b", true, false, null)
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.totalTokens()).isEqualTo(8);
        assertThat(response.modelName()).isEqualTo("qwen3:30b");
        verify(defaultLlmClient).callChatWithTokenUsage(
                any(Prompt.class),
                eq(ModelCapability.FAST_RELIABLE),
                eq(true),
                eq(false),
                isNull(),
                eq("qwen3:30b")
        );
        verifyNoInteractions(openAiResponsesClient);
    }
}
