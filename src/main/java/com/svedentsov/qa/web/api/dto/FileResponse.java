package com.svedentsov.qa.web.api.dto;

import com.svedentsov.qa.assistant.contract.AssistantSourceHandle;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Public file metadata. Internal owner and storage locator fields are intentionally absent. */
public record FileResponse(
        UUID id,
        String fileName,
        String mimeType,
        long fileSize,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        UUID projectId,
        UUID spaceId,
        AssistantSourceHandle source,
        Long sourceVersionNumber
) {
}
