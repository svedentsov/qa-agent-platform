package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SourceIndexingReceipt(
        UUID receiptId,
        UUID sourceId,
        UUID versionId,
        UUID indexingEventId,
        UUID claimToken,
        String documentId,
        String rawContentHash,
        String extractedContentHash,
        long indexedChunkCount,
        Instant indexedAt
) {

    public SourceIndexingReceipt {
        receiptId = Objects.requireNonNull(receiptId, "receiptId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        indexingEventId = Objects.requireNonNull(indexingEventId, "indexingEventId");
        claimToken = Objects.requireNonNull(claimToken, "claimToken");
        documentId = requireText(documentId, "documentId");
        rawContentHash = requireText(rawContentHash, "rawContentHash");
        extractedContentHash = requireText(extractedContentHash, "extractedContentHash");
        indexedAt = Objects.requireNonNull(indexedAt, "indexedAt");
        if (indexedChunkCount <= 0) {
            throw new IllegalArgumentException("indexedChunkCount must be positive");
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
