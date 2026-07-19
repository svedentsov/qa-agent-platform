package com.svedentsov.qa.assistant.contract;

import java.util.Map;

public record AssistantSourceCitation(
        String sourceName,
        String textSnippet,
        Map<String, Object> metadata,
        String chunkId,
        Double similarityScore
) {
    public AssistantSourceCitation {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
}
