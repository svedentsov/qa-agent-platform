package com.svedentsov.qa.rag.fast;

import java.util.Map;
import java.util.UUID;

public record FastRagFact(
        UUID id,
        String documentId,
        String sourceName,
        String sourceType,
        String sourceVersion,
        String entity,
        String attribute,
        String value,
        double confidence,
        String sourceSpan,
        Integer sourceOffsetStart,
        Integer sourceOffsetEnd,
        Map<String, Object> metadata
) {
}
