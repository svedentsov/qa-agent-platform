package com.svedentsov.qa.assistant.contract;

import java.time.Instant;
import java.util.UUID;

public record AssistantFileSourceRegistration(
        UUID fileId,
        UUID knowledgePageId,
        String ownerId,
        String displayName,
        String mimeType,
        UUID projectId,
        UUID spaceId,
        String storageUri,
        long contentSizeBytes,
        String contentHash,
        Instant legacyUpdatedAt
) {
}
