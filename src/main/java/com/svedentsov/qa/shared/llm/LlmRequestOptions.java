package com.svedentsov.qa.shared.llm;

public record LlmRequestOptions(
        LlmProvider provider,
        String modelName,
        boolean json,
        boolean applySystemPrompt,
        Integer maxOutputTokens
) {
    public static LlmRequestOptions ollama(boolean json, boolean applySystemPrompt, Integer maxOutputTokens) {
        return new LlmRequestOptions(LlmProvider.OLLAMA, null, json, applySystemPrompt, maxOutputTokens);
    }

    public boolean isOpenAi() {
        return provider == LlmProvider.OPENAI;
    }

    public LlmProvider effectiveProvider() {
        return provider == null ? LlmProvider.OLLAMA : provider;
    }
}
