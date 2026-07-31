package com.svedentsov.qa.shared.llm;

import java.util.List;
import java.util.Map;

public record LlmRequestOptions(
        LlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens,
        JsonSchemaResponseFormat structuredOutputSchema,
        List<Map<String, Object>> tools,
        Object toolChoice,
        List<Map<String, Object>> inputItems,
        String previousResponseId,
        Boolean store,
        OllamaRuntimeOptions ollamaRuntimeOptions
) {
    public LlmRequestOptions {
        tools = tools == null ? List.of() : List.copyOf(tools);
        inputItems = inputItems == null ? List.of() : List.copyOf(inputItems);
        previousResponseId = previousResponseId == null || previousResponseId.isBlank()
                ? null
                : previousResponseId.trim();
    }

    public LlmRequestOptions(
            LlmProvider provider,
            String modelName,
            boolean json,
            boolean applySystemPrompt,
            Integer maxOutputTokens,
            JsonSchemaResponseFormat structuredOutputSchema,
            List<Map<String, Object>> tools,
            Object toolChoice,
            List<Map<String, Object>> inputItems,
            String previousResponseId,
            Boolean store) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens, structuredOutputSchema,
                tools, toolChoice, inputItems, previousResponseId, store, null);
    }

    public LlmRequestOptions(
            LlmProvider provider,
            String modelName,
            boolean json,
            boolean applySystemPrompt,
            Integer maxOutputTokens,
            JsonSchemaResponseFormat structuredOutputSchema) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens, structuredOutputSchema,
                List.of(), null, List.of(), null, null);
    }

    public LlmRequestOptions(
            LlmProvider provider,
            String modelName,
            boolean json,
            boolean applySystemPrompt,
            Integer maxOutputTokens) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens, null);
    }

    public static LlmRequestOptions ollama(boolean json, boolean applySystemPrompt, Integer maxOutputTokens) {
        return new LlmRequestOptions(LlmProvider.OLLAMA, null, json, applySystemPrompt, maxOutputTokens, null,
                List.of(), null, List.of(), null, null);
    }

    public boolean isOpenAi() {
        return provider == LlmProvider.OPENAI;
    }

    public boolean hasTools() {
        return tools != null && !tools.isEmpty();
    }

    public boolean hasStructuredOutputSchema() {
        return structuredOutputSchema != null && structuredOutputSchema.isUsable();
    }

    public LlmRequestOptions withStructuredOutputSchema(JsonSchemaResponseFormat schema) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens, schema,
                tools, toolChoice, inputItems, previousResponseId, store, ollamaRuntimeOptions);
    }

    public LlmRequestOptions withTools(List<Map<String, Object>> tools, Object toolChoice) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens,
                structuredOutputSchema, tools, toolChoice, inputItems, previousResponseId, store,
                ollamaRuntimeOptions);
    }

    public LlmRequestOptions withProviderContinuation(
            String previousResponseId,
            List<Map<String, Object>> inputItems
    ) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens,
                structuredOutputSchema, tools, toolChoice, inputItems, previousResponseId, store,
                ollamaRuntimeOptions);
    }

    public LlmRequestOptions withStore(Boolean store) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens,
                structuredOutputSchema, tools, toolChoice, inputItems, previousResponseId, store,
                ollamaRuntimeOptions);
    }

    public LlmRequestOptions withOllamaRuntimeOptions(OllamaRuntimeOptions options) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens,
                structuredOutputSchema, tools, toolChoice, inputItems, previousResponseId, store, options);
    }

    public boolean hasInputItems() {
        return inputItems != null && !inputItems.isEmpty();
    }

    public boolean hasPreviousResponseId() {
        return previousResponseId != null && !previousResponseId.isBlank();
    }

    public LlmProvider effectiveProvider() {
        return provider == null ? LlmProvider.OLLAMA : provider;
    }
}
