package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import java.time.Instant;
import java.util.UUID;

public record LegacySourceBackfillDiagnostics(
        boolean startupEnabled,
        boolean manualEnabled,
        String runKey,
        int batchSize,
        int maxBatchesPerInvocation,
        long timeoutSeconds,
        RunStatus run,
        LegacySourceBackfillQueueStats queue
) {

    public record RunStatus(
            UUID runId,
            SourceBackfillStatus status,
            SourceBackfillCounters counters,
            UUID lastFileId,
            String errorCode,
            Instant startedAt,
            Instant updatedAt,
            Instant finishedAt
    ) {
    }
}
