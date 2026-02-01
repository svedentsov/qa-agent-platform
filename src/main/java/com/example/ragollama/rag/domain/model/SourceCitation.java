package com.example.ragollama.rag.domain.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

public record SourceCitation(
        String sourceName,
        String textSnippet,
        Map<String, Object> metadata,
        String chunkId,
        Float similarityScore
) {
}
