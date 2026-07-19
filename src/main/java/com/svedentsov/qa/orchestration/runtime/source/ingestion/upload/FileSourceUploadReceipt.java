package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record FileSourceUploadReceipt(
        UUID receiptId,
        UUID fileId,
        UUID knowledgePageId,
        UUID sourceId,
        UUID versionId,
        long versionNumber,
        UUID extractionEventId,
        String storageUri,
        String mimeType,
        String contentHash,
        long contentSizeBytes,
        Instant createdAt,
        boolean newlyCreated
) {

    public FileSourceUploadReceipt {
        receiptId = Objects.requireNonNull(receiptId, "receiptId");
        fileId = Objects.requireNonNull(fileId, "fileId");
        knowledgePageId = Objects.requireNonNull(knowledgePageId, "knowledgePageId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        extractionEventId = Objects.requireNonNull(extractionEventId, "extractionEventId");
        storageUri = Objects.requireNonNull(storageUri, "storageUri");
        mimeType = Objects.requireNonNull(mimeType, "mimeType");
        contentHash = Objects.requireNonNull(contentHash, "contentHash");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        if (versionNumber <= 0) {
            throw new IllegalArgumentException("versionNumber must be positive");
        }
        if (contentSizeBytes < 0) {
            throw new IllegalArgumentException("contentSizeBytes must be non-negative");
        }
    }

    FileSourceUploadReceipt asExisting() {
        return newlyCreated
                ? new FileSourceUploadReceipt(
                        receiptId,
                        fileId,
                        knowledgePageId,
                        sourceId,
                        versionId,
                        versionNumber,
                        extractionEventId,
                        storageUri,
                        mimeType,
                        contentHash,
                        contentSizeBytes,
                        createdAt,
                        false
                )
                : this;
    }
}
