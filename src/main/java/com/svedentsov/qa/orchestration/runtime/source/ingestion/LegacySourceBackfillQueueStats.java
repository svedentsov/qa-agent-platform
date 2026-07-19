package com.svedentsov.qa.orchestration.runtime.source.ingestion;

public record LegacySourceBackfillQueueStats(
        long extractionPending,
        long extractionClaimed,
        long indexingPending,
        long indexingClaimed,
        long retryWaiting,
        long deadLettered
) {
}
