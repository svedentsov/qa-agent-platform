package com.svedentsov.qa.shared.llm;

import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class LlmClientTest {

    @Test
    void buildOptionsDisablesInternalToolExecutionForGenericChatCalls() {
        LlmClient client = new LlmClient(null, null, null, null, null);

        OllamaChatOptions options = ReflectionTestUtils.invokeMethod(client, "buildOptions", "local-model", false);

        assertThat(options).isNotNull();
        assertThat(options.getModel()).isEqualTo("local-model");
        assertThat(options.getInternalToolExecutionEnabled()).isFalse();
        assertThat(options.getFormat()).isNull();
    }

    @Test
    void buildOptionsKeepsJsonFormatWithInternalToolExecutionDisabled() {
        LlmClient client = new LlmClient(null, null, null, null, null);

        OllamaChatOptions options = ReflectionTestUtils.invokeMethod(client, "buildOptions", "local-model", true);

        assertThat(options).isNotNull();
        assertThat(options.getInternalToolExecutionEnabled()).isFalse();
        assertThat(options.getFormat()).isEqualTo("json");
    }

    @Test
    void applyMaxOutputTokensSetsProviderPredictionLimit() {
        LlmClient client = new LlmClient(null, null, null, null, null);
        OllamaChatOptions options = ReflectionTestUtils.invokeMethod(client, "buildOptions", "local-model", false);

        ReflectionTestUtils.invokeMethod(client, "applyMaxOutputTokens", options, 2048);

        assertThat(options).isNotNull();
        assertThat(options.getNumPredict()).isEqualTo(2048);
    }

}
