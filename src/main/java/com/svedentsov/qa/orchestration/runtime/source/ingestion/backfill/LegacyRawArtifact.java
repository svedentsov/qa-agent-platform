package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import java.util.Objects;

public record LegacyRawArtifact(
        String storageLocation,
        String storageUri,
        long byteSize,
        String sha256
) {

    public LegacyRawArtifact {
        storageLocation = requireNonBlank(storageLocation, "storageLocation");
        storageUri = requireNonBlank(storageUri, "storageUri");
        sha256 = requireNonBlank(sha256, "sha256");
        if (byteSize < 0) {
            throw new IllegalArgumentException("byteSize must be non-negative");
        }
        if (!sha256.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("sha256 must be a lowercase SHA-256 value");
        }
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
