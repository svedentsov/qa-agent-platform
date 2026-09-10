package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.Summary;
import com.svedentsov.qa.pushquality.dataset.domain.PushGoldenWorkingRevisionGate.View;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public interface PushGoldenWorkingRevisionGatePort {
    record Claimed(
        View gate,
        long fenceGeneration,
        String testRunStatus,
        String testRunFailureCode,
        int testRunItems,
        int completedRunItems,
        int failedRunItems,
        JsonNode metrics,
        int requiredItems,
        long currentDatasetRevision,
        int immutableItems,
        int labeledItems,
        int exactOracleItems,
        int distinctInputs
    ) { }

    Mono<Long> discoverMissing();

    Mono<Claimed> claimNext(String ownerId, Duration leaseDuration);

    Mono<View> finish(
        Claimed claimed,
        String ownerId,
        boolean passed,
        String failureCode,
        Summary summary,
        Instant completedAt
    );

    Mono<View> find(UUID projectId, UUID goldenDatasetId, UUID datasetRevisionId);
}
