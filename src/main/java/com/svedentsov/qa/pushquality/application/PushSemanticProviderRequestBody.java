package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
    .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Builds the credential-free JSON body sent to the semantic LLM provider.
 */
public final class PushSemanticProviderRequestBody {

    private PushSemanticProviderRequestBody() {
    }

    public static Map<String, Object> from(SecuredRequest request) {
        SecuredRequest secured = Objects.requireNonNull(request, "request");
        LlmRequestOptions options = secured.requestOptions();
        OllamaRuntimeOptions runtime = Objects.requireNonNull(
            options.ollamaRuntimeOptions(),
            "ollamaRuntimeOptions"
        );
        Map<String, Object> generation = new LinkedHashMap<>();
        generation.put("temperature", runtime.temperature());
        generation.put("seed", runtime.seed());
        generation.put("num_ctx", runtime.numContextTokens());
        generation.put("top_p", runtime.topP());
        generation.put("top_k", runtime.topK());
        generation.put("min_p", runtime.minP());
        generation.put("repeat_penalty", runtime.repeatPenalty());
        generation.put("num_predict", options.maxOutputTokens());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", options.modelName());
        body.put("messages", List.of(
            Map.of(
                "role", "system",
                "content", secured.promptEnvelope().systemMessage()
            ),
            Map.of(
                "role", "user",
                "content", secured.promptEnvelope().userMessage()
            )
        ));
        body.put("stream", false);
        body.put("format", options.structuredOutputSchema().schema());
        body.put("options", generation);
        body.put(
            "think",
            runtime.reasoningLevel().name().toLowerCase(Locale.ROOT)
        );
        return body;
    }
}
