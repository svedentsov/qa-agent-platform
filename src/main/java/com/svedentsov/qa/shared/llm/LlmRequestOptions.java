package com.svedentsov.qa.shared.llm;

public record LlmRequestOptions(
        LlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens,
        JsonSchemaResponseFormat structuredOutputSchema
) {
    public LlmRequestOptions(
            LlmProvider provider,
            String modelName,
            boolean json,
            boolean applySystemPrompt,
            Integer maxOutputTokens) {
        this(provider, modelName, json, applySystemPrompt, maxOutputTokens, null);
    }

    public static LlmRequestOptions ollama(boolean json, boolean applySystemPrompt, Integer maxOutputTokens) {
        return new LlmRequestOptions(LlmProvider.OLLAMA, null, json, applySystemPrompt, maxOutputTokens, null);
    }

    public boolean isOpenAi() {
        return provider == LlmProvider.OPENAI;
    }

    public boolean hasStructuredOutputSchema() {
        return structuredOutputSchema != null && structuredOutputSchema.isUsable();
    }

    public LlmRequestOptions withStructuredOutputSchema(JsonSchemaResponseFormat schema) {
        return new LlmRequestOptions(provider, modelName, json, applySystemPrompt, maxOutputTokens, schema);
    }

    public LlmProvider effectiveProvider() {
        return provider == null ? LlmProvider.OLLAMA : provider;
    }
}
