package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record SourceExtractionResult(
        UUID extractionId,
        UUID sourceId,
        UUID versionId,
        UUID extractionEventId,
        UUID claimToken,
        UUID fileId,
        UUID knowledgePageId,
        String rawContentHash,
        String extractedContentHash,
        String extractedContent,
        long extractedCharCount,
        long extractedByteCount,
        String parserId,
        Instant createdAt
) {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");

    public SourceExtractionResult {
        extractionId = Objects.requireNonNull(extractionId, "extractionId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        extractionEventId = Objects.requireNonNull(extractionEventId, "extractionEventId");
        claimToken = Objects.requireNonNull(claimToken, "claimToken");
        fileId = Objects.requireNonNull(fileId, "fileId");
        rawContentHash = requireHash(rawContentHash, "rawContentHash");
        extractedContentHash = requireHash(extractedContentHash, "extractedContentHash");
        extractedContent = Objects.requireNonNull(extractedContent, "extractedContent");
        parserId = requireText(parserId, "parserId");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        if (extractedContent.isBlank()) {
            throw new IllegalArgumentException("extractedContent must not be blank");
        }
        if (extractedCharCount != extractedContent.codePointCount(0, extractedContent.length())) {
            throw new IllegalArgumentException("extractedCharCount does not match extractedContent");
        }
        if (extractedByteCount != extractedContent.getBytes(StandardCharsets.UTF_8).length) {
            throw new IllegalArgumentException("extractedByteCount does not match UTF-8 content");
        }
    }

    private static String requireHash(String value, String name) {
        String normalized = requireText(value, name);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(name + " must be a lowercase SHA-256 hash");
        }
        return normalized;
    }

    private static String requireText(String value, String name) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
