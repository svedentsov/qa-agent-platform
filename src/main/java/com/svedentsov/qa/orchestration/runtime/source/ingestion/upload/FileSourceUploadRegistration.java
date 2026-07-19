package com.svedentsov.qa.orchestration.runtime.source.ingestion.upload;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public record FileSourceUploadRegistration(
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

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");

    public FileSourceUploadRegistration {
        fileId = Objects.requireNonNull(fileId, "fileId");
        knowledgePageId = Objects.requireNonNull(knowledgePageId, "knowledgePageId");
        ownerId = requireNonBlank(ownerId, "ownerId");
        displayName = requireNonBlank(displayName, "displayName");
        mimeType = requireNonBlank(mimeType, "mimeType");
        storageUri = requireNonBlank(storageUri, "storageUri");
        URI parsedStorageUri = URI.create(storageUri);
        if (parsedStorageUri.getScheme() == null || parsedStorageUri.getScheme().isBlank()) {
            throw new IllegalArgumentException("storageUri must contain a URI scheme");
        }
        if (contentSizeBytes < 0) {
            throw new IllegalArgumentException("contentSizeBytes must be non-negative");
        }
        if (contentHash == null || !SHA_256.matcher(contentHash).matches()) {
            throw new IllegalArgumentException("contentHash must be a lowercase SHA-256 hash");
        }
        legacyUpdatedAt = Objects.requireNonNull(legacyUpdatedAt, "legacyUpdatedAt");
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
