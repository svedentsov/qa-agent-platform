package com.svedentsov.qa.shared.llm;

import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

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

    @Test
    void buildOptionsAppliesSchemaAndPinnedRuntimeOverrides() {
        LlmClient client = new LlmClient(null, null, null, null, null);
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", List.of("status")
        );
        LlmRequestOptions request = new LlmRequestOptions(
                LlmProvider.OLLAMA,
                "gpt-oss:20b",
                true,
                false,
                256,
                new JsonSchemaResponseFormat(
                        "finding-verify-v1",
                        schema,
                        true
                )
        ).withOllamaRuntimeOptions(
                OllamaRuntimeOptions.deterministic(
                        8192,
                        424242,
                        OllamaRuntimeOptions.ReasoningLevel.MEDIUM
                )
        );

        OllamaChatOptions options = ReflectionTestUtils.invokeMethod(
                client,
                "buildOptions",
                "gpt-oss:20b",
                request
        );

        assertThat(options).isNotNull();
        assertThat(options.getFormat()).isEqualTo(schema);
        assertThat(options.getTemperature()).isZero();
        assertThat(options.getSeed()).isEqualTo(424242);
        assertThat(options.getNumCtx()).isEqualTo(8192);
        assertThat(options.getTopP()).isEqualTo(1.0d);
        assertThat(options.getTopK()).isZero();
        assertThat(options.getMinP()).isZero();
        assertThat(options.getRepeatPenalty()).isEqualTo(1.0d);
        assertThat(options.getNumPredict()).isEqualTo(256);
        assertThat(options.getThinkOption().toJsonValue())
                .isEqualTo("medium");
        assertThat(options.getInternalToolExecutionEnabled()).isFalse();
    }

}
