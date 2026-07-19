package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SourceIngestionOutboxEvent(
        UUID eventId,
        UUID sourceId,
        UUID versionId,
        SourceIngestionStage stage,
        SourceIngestionEventType eventType,
        int eventSchemaVersion,
        SourceOutboxStatus status,
        String idempotencyKey,
        String payloadJson,
        Instant availableAt,
        String claimedBy,
        UUID claimToken,
        Instant claimedAt,
        Instant leaseExpiresAt,
        int attemptCount,
        int maxAttempts,
        String lastErrorCode,
        String lastErrorMessage,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        Instant deadLetteredAt,
        long optimisticVersion
) {

    public static final int CURRENT_EVENT_SCHEMA_VERSION = 1;

    public SourceIngestionOutboxEvent {
        eventId = Objects.requireNonNull(eventId, "eventId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        stage = Objects.requireNonNull(stage, "stage");
        eventType = Objects.requireNonNull(eventType, "eventType");
        if (eventType.stage() != stage) {
            throw new IllegalArgumentException("eventType must match ingestion stage");
        }
        if (eventSchemaVersion != CURRENT_EVENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported source ingestion event schema version: "
                    + eventSchemaVersion);
        }
        status = Objects.requireNonNull(status, "status");
        idempotencyKey = requireNonBlank(idempotencyKey, "idempotencyKey");
        payloadJson = requireNonBlank(payloadJson, "payloadJson");
        availableAt = Objects.requireNonNull(availableAt, "availableAt");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        claimedBy = trimToNull(claimedBy);
        lastErrorCode = trimToNull(lastErrorCode);
        lastErrorMessage = trimToNull(lastErrorMessage);
        if (attemptCount < 0 || maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must be between zero and maxAttempts");
        }
        if (optimisticVersion < 0) {
            throw new IllegalArgumentException("optimisticVersion must be non-negative");
        }
        boolean claimed = status == SourceOutboxStatus.CLAIMED;
        boolean allClaimFieldsPresent = claimedBy != null
                && claimToken != null
                && claimedAt != null
                && leaseExpiresAt != null;
        boolean anyClaimFieldPresent = claimedBy != null
                || claimToken != null
                || claimedAt != null
                || leaseExpiresAt != null;
        if ((claimed && !allClaimFieldsPresent) || (!claimed && anyClaimFieldPresent)) {
            throw new IllegalArgumentException("claim fields must be present only for CLAIMED events");
        }
        if (claimed && !leaseExpiresAt.isAfter(claimedAt)) {
            throw new IllegalArgumentException("leaseExpiresAt must be after claimedAt");
        }
        if ((status == SourceOutboxStatus.COMPLETED) != (completedAt != null)) {
            throw new IllegalArgumentException("completedAt must be present only for COMPLETED events");
        }
        if ((status == SourceOutboxStatus.DEAD_LETTER) != (deadLetteredAt != null)) {
            throw new IllegalArgumentException("deadLetteredAt must be present only for DEAD_LETTER events");
        }
    }

    public boolean claimed() {
        return status == SourceOutboxStatus.CLAIMED;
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
