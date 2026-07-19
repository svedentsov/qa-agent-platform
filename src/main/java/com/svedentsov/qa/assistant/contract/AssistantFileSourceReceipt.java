package com.svedentsov.qa.assistant.contract;

import java.time.Instant;
import java.util.UUID;

public record AssistantFileSourceReceipt(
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
}
