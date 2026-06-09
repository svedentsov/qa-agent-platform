package com.svedentsov.qa.shared.llm;

import java.util.Locale;

public enum LlmProvider {
    OLLAMA,
    OPENAI;

    public static LlmProvider from(String value) {
        if (value == null || value.isBlank()) {
            return OLLAMA;
        }
        try {
            return LlmProvider.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return OLLAMA;
        }
    }
}
