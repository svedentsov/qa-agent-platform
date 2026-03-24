package com.svedentsov.rag.rag.domain.model;

import java.util.Map;

public record SourceCitation(
        String sourceName,
        String textSnippet,
        Map<String, Object> metadata,
        String chunkId,
        Float similarityScore
) {
}
