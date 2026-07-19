package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record LegacyKnowledgePageRecord(
        UUID pageId,
        UUID sourceFileId,
        Instant updatedAt
) {

    public LegacyKnowledgePageRecord {
        pageId = Objects.requireNonNull(pageId, "pageId");
        sourceFileId = Objects.requireNonNull(sourceFileId, "sourceFileId");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
