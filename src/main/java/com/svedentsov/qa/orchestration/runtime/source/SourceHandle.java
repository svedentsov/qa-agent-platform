package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Public source identity pinned to an immutable content version. Authorization and storage fields
 * intentionally stay in the internal registry record and are never components of this DTO.
 */
public record SourceHandle(
        UUID sourceId,
        UUID versionId,
        String displayName,
        List<String> aliases,
        String contentHash,
        String mimeType,
        long size,
        SourceLifecycleStatus status,
        SourceFailureCode failureCode,
        String failureMessage,
        Instant createdAt,
        Instant readyAt
) implements SourceEvidenceResolution.AuthorizedSource {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-fA-F]{64}$");

    public SourceHandle {
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        displayName = requireNonBlank(displayName, "displayName");
        aliases = aliases == null
                ? List.of()
                : aliases.stream()
                .map(alias -> requireNonBlank(alias, "alias"))
                .distinct()
                .toList();
        contentHash = requireSha256(contentHash);
        mimeType = requireNonBlank(mimeType, "mimeType");
        if (size < 0) {
            throw new IllegalArgumentException("size must be greater than or equal to zero");
        }
        status = Objects.requireNonNull(status, "status");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");

        if (readyAt != null && readyAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("readyAt must not be before createdAt");
        }
        if (status == SourceLifecycleStatus.READY && readyAt == null) {
            throw new IllegalArgumentException("readyAt is required for a READY source");
        }
        boolean failureState = status == SourceLifecycleStatus.FAILED
                || status == SourceLifecycleStatus.QUARANTINED;
        if (failureState && failureCode == null) {
            throw new IllegalArgumentException("failureCode is required for a FAILED or QUARANTINED source");
        }
        if (!failureState && failureCode != null) {
            throw new IllegalArgumentException("failureCode is only valid for FAILED or QUARANTINED sources");
        }

        if (failureCode == null) {
            failureMessage = null;
        } else {
            SourceFailure publicFailure = SourceFailure.fromInternal(failureCode);
            failureCode = publicFailure.code();
            failureMessage = publicFailure.message();
        }
    }

    @Override
    public boolean ready() {
        return status == SourceLifecycleStatus.READY;
    }

    private static String requireSha256(String value) {
        String hash = requireNonBlank(value, "contentHash");
        if (!SHA_256.matcher(hash).matches()) {
            throw new IllegalArgumentException("contentHash must be a 64-character SHA-256 value");
        }
        return hash.toLowerCase(Locale.ROOT);
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
