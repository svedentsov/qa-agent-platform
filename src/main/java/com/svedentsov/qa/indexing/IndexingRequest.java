package com.svedentsov.qa.indexing;

import java.util.Map;

public record IndexingRequest(
        String documentId,
        String sourceName,
        String textContent,
        Map<String, Object> metadata
) {
}
