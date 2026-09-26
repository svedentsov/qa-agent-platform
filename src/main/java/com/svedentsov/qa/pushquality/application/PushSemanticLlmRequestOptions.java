package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.pushquality.domain.PushOllamaRuntimeOptions;

import java.util.List;
import java.util.Map;

/**
 * Provider-request snapshot owned by Push Quality. The fields preserve the
 * security-relevant null, default, continuation, tool and storage semantics
 * required by the existing request guard.
 */
public record PushSemanticLlmRequestOptions(
    PushLlmProvider provider,
    String modelName,
    boolean json,
    boolean applySystemPrompt,
    Integer maxOutputTokens,
    PushSemanticResponseFormat structuredOutputSchema,
    List<Map<String, Object>> tools,
    Object toolChoice,
    List<Map<String, Object>> inputItems,
    String previousResponseId,
    Boolean store,
    PushOllamaRuntimeOptions ollamaRuntimeOptions
) {
    public PushSemanticLlmRequestOptions {
        tools = tools == null ? List.of() : List.copyOf(tools);
        inputItems = inputItems == null ? List.of() : List.copyOf(inputItems);
        previousResponseId = previousResponseId == null || previousResponseId.isBlank()
            ? null
            : previousResponseId.trim();
    }

    public PushSemanticLlmRequestOptions(
        PushLlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens,
        PushSemanticResponseFormat structuredOutputSchema,
        List<Map<String, Object>> tools,
        Object toolChoice,
        List<Map<String, Object>> inputItems,
        String previousResponseId,
        Boolean store
    ) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, tools, toolChoice, inputItems,
            previousResponseId, store, null);
    }

    public PushSemanticLlmRequestOptions(
        PushLlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens,
        PushSemanticResponseFormat structuredOutputSchema
    ) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, List.of(), null, List.of(), null, null);
    }

    public PushSemanticLlmRequestOptions(
        PushLlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens
    ) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens, null);
    }

    public static PushSemanticLlmRequestOptions ollama(
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens
    ) {
        return new PushSemanticLlmRequestOptions(
            PushLlmProvider.OLLAMA, null, json, applySystemPrompt,
            maxOutputTokens, null, List.of(), null, List.of(), null, null
        );
    }

    public boolean isOpenAi() {
        return provider == PushLlmProvider.OPENAI;
    }

    public boolean hasTools() {
        return tools != null && !tools.isEmpty();
    }

    public boolean hasStructuredOutputSchema() {
        return structuredOutputSchema != null
            && structuredOutputSchema.isUsable();
    }

    public PushSemanticLlmRequestOptions withStructuredOutputSchema(
        PushSemanticResponseFormat schema
    ) {
        return new PushSemanticLlmRequestOptions(
            provider, modelName, json, applySystemPrompt, maxOutputTokens,
            schema, tools, toolChoice, inputItems, previousResponseId, store,
            ollamaRuntimeOptions
        );
    }

    public PushSemanticLlmRequestOptions withTools(
        List<Map<String, Object>> tools,
        Object toolChoice
    ) {
        return new PushSemanticLlmRequestOptions(
            provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, tools, toolChoice, inputItems,
            previousResponseId, store, ollamaRuntimeOptions
        );
    }

    public PushSemanticLlmRequestOptions withProviderContinuation(
        String previousResponseId,
        List<Map<String, Object>> inputItems
    ) {
        return new PushSemanticLlmRequestOptions(
            provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, tools, toolChoice, inputItems,
            previousResponseId, store, ollamaRuntimeOptions
        );
    }

    public PushSemanticLlmRequestOptions withStore(Boolean store) {
        return new PushSemanticLlmRequestOptions(
            provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, tools, toolChoice, inputItems,
            previousResponseId, store, ollamaRuntimeOptions
        );
    }

    public PushSemanticLlmRequestOptions withOllamaRuntimeOptions(
        PushOllamaRuntimeOptions options
    ) {
        return new PushSemanticLlmRequestOptions(
            provider, modelName, json, applySystemPrompt, maxOutputTokens,
            structuredOutputSchema, tools, toolChoice, inputItems,
            previousResponseId, store, options
        );
    }

    public boolean hasInputItems() {
        return inputItems != null && !inputItems.isEmpty();
    }

    public boolean hasPreviousResponseId() {
        return previousResponseId != null && !previousResponseId.isBlank();
    }

    public PushLlmProvider effectiveProvider() {
        return provider == null ? PushLlmProvider.OLLAMA : provider;
    }
}
