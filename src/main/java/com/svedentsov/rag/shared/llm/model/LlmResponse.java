package com.svedentsov.rag.shared.llm.model;

import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;

public record LlmResponse(
        String content,
        Usage usage,
        ChatResponseMetadata metadata
) {
}
