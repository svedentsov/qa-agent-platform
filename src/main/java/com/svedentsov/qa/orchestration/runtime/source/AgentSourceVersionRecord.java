package com.svedentsov.qa.orchestration.runtime.source;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Internal immutable content-version state. The storage URI must never enter a public DTO. */
record AgentSourceVersionRecord(
        UUID versionId,
        UUID sourceId,
        long versionNumber,
        String contentHash,
        String contentHashAlgorithm,
        String storageUri,
        String mimeType,
        long contentSizeBytes,
        SourceLifecycleStatus status,
        SourceFailureCode failureCode,
        String failureMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt,
        Instant deletedAt
) {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final Pattern STORAGE_URI = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*://\\S+$");

    AgentSourceVersionRecord {
        versionId = Objects.requireNonNull(versionId, "versionId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        if (versionNumber <= 0) {
            throw new IllegalArgumentException("versionNumber must be greater than zero");
        }
        contentHash = requireNonBlank(contentHash, "contentHash").toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(contentHash).matches()) {
            throw new IllegalArgumentException("contentHash must be a 64-character SHA-256 value");
        }
        contentHashAlgorithm = requireNonBlank(contentHashAlgorithm, "contentHashAlgorithm");
        if (!"SHA-256".equals(contentHashAlgorithm)) {
            throw new IllegalArgumentException("contentHashAlgorithm must be SHA-256");
        }
        storageUri = requireNonBlank(storageUri, "storageUri");
        if (!STORAGE_URI.matcher(storageUri).matches()) {
            throw new IllegalArgumentException("storageUri must be an absolute scheme URI without whitespace");
        }
        mimeType = requireNonBlank(mimeType, "mimeType");
        if (contentSizeBytes < 0) {
            throw new IllegalArgumentException("contentSizeBytes must be greater than or equal to zero");
        }
        status = Objects.requireNonNull(status, "status");
        failureMessage = trimToNull(failureMessage);
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");

        boolean failed = status == SourceLifecycleStatus.FAILED
                || status == SourceLifecycleStatus.QUARANTINED;
        if (failed && failureCode == null) {
            throw new IllegalArgumentException("failureCode is required for FAILED or QUARANTINED status");
        }
        if (!failed && (failureCode != null || failureMessage != null)) {
            throw new IllegalArgumentException("failure details are only valid for FAILED or QUARANTINED status");
        }
        if (status == SourceLifecycleStatus.READY && readyAt == null) {
            throw new IllegalArgumentException("readyAt is required for READY status");
        }
        if (status == SourceLifecycleStatus.DELETED && deletedAt == null) {
            throw new IllegalArgumentException("deletedAt is required for DELETED status");
        }
        if (status != SourceLifecycleStatus.DELETED && deletedAt != null) {
            throw new IllegalArgumentException("deletedAt is only valid for DELETED status");
        }
        if (updatedAt.isBefore(createdAt)
                || (readyAt != null && readyAt.isBefore(createdAt))
                || (deletedAt != null && deletedAt.isBefore(createdAt))) {
            throw new IllegalArgumentException("version timestamps must not be before createdAt");
        }
    }

    SourceHandle toHandle(AgentSourceRecord source) {
        Objects.requireNonNull(source, "source");
        if (!sourceId.equals(source.sourceId())) {
            throw new IllegalArgumentException("version does not belong to source");
        }
        return new SourceHandle(
                sourceId,
                versionId,
                source.displayName(),
                source.aliases(),
                contentHash,
                mimeType,
                contentSizeBytes,
                status,
                failureCode,
                failureMessage,
                createdAt,
                readyAt
        );
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
