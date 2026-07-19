package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

record SourceExtractionDraft(
        String content,
        String contentHash,
        long characterCount,
        long byteCount,
        String parserId
) {

    SourceExtractionDraft {
        content = Objects.requireNonNull(content, "content");
        contentHash = requireText(contentHash, "contentHash");
        parserId = requireText(parserId, "parserId");
        if (content.isBlank()) {
            throw new SourceIngestionPermanentException("Extracted source content is empty");
        }
        if (characterCount != content.codePointCount(0, content.length())) {
            throw new IllegalArgumentException("characterCount does not match content");
        }
        if (byteCount != content.getBytes(StandardCharsets.UTF_8).length) {
            throw new IllegalArgumentException("byteCount does not match UTF-8 content");
        }
    }

    private static String requireText(String value, String name) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
