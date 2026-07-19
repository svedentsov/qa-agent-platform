package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SourceBackfillRun(
        UUID runId,
        String runKey,
        SourceBackfillStatus status,
        SourceBackfillCounters counters,
        String checkpointJson,
        String errorCode,
        String errorMessage,
        Instant startedAt,
        Instant finishedAt,
        Instant createdAt,
        Instant updatedAt,
        long optimisticVersion
) {

    public SourceBackfillRun {
        runId = Objects.requireNonNull(runId, "runId");
        runKey = requireNonBlank(runKey, "runKey");
        status = Objects.requireNonNull(status, "status");
        counters = Objects.requireNonNull(counters, "counters");
        checkpointJson = requireNonBlank(checkpointJson, "checkpointJson");
        errorCode = trimToNull(errorCode);
        errorMessage = trimToNull(errorMessage);
        startedAt = Objects.requireNonNull(startedAt, "startedAt");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        if (optimisticVersion < 0) {
            throw new IllegalArgumentException("optimisticVersion must be non-negative");
        }
        if (status.terminal() != (finishedAt != null)) {
            throw new IllegalArgumentException("finishedAt must be present only for terminal backfill runs");
        }
        if ((status == SourceBackfillStatus.FAILED) != (errorCode != null)) {
            throw new IllegalArgumentException("errorCode must be present only for FAILED backfill runs");
        }
        if (errorMessage != null && errorCode == null) {
            throw new IllegalArgumentException("errorMessage requires errorCode");
        }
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
