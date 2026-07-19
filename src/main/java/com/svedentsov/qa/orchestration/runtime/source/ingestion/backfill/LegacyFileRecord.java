package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record LegacyFileRecord(
        UUID fileId,
        String ownerId,
        String fileName,
        String storageLocation,
        String mimeType,
        long declaredSizeBytes,
        Instant createdAt,
        Instant updatedAt,
        UUID projectId,
        UUID spaceId
) {

    public LegacyFileRecord {
        fileId = Objects.requireNonNull(fileId, "fileId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        fileName = requireNonBlank(fileName, "fileName");
        storageLocation = requireNonBlank(storageLocation, "storageLocation");
        mimeType = requireNonBlank(mimeType, "mimeType");
        if (declaredSizeBytes < 0) {
            throw new IllegalArgumentException("declaredSizeBytes must be non-negative");
        }
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
