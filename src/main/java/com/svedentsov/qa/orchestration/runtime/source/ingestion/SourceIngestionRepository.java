package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public interface SourceIngestionRepository {

    Mono<SourceIngestionOutboxEvent> enqueue(
            UUID sourceId,
            UUID versionId,
            SourceIngestionStage stage,
            String payloadJson,
            Instant availableAt,
            int maxAttempts
    );

    Mono<SourceIngestionOutboxEvent> claimNext(String workerId, Instant now, Duration leaseTtl);

    Mono<Boolean> renewClaimLease(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant now,
            Instant leaseExpiresAt
    );

    Mono<SourceIngestionOutboxEvent> completeClaim(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant now
    );

    Mono<SourceIngestionOutboxEvent> retryOrDeadLetter(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant nextAvailableAt,
            String errorCode,
            String errorMessage,
            Instant now
    );

    Mono<SourceIngestionOutboxEvent> deadLetterClaim(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            String errorCode,
            String errorMessage,
            Instant now
    );

    Mono<SourceLifecycleStatus> findVersionStatus(UUID sourceId, UUID versionId);

    Mono<Boolean> transitionVersion(
            UUID sourceId,
            UUID versionId,
            SourceLifecycleStatus expectedStatus,
            SourceLifecycleStatus nextStatus,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant now
    );

    Mono<SourceBackfillRun> startBackfill(String runKey, String checkpointJson, Instant now);

    Mono<SourceBackfillRun> findBackfillByRunKey(String runKey);

    Mono<SourceBackfillRun> incrementBackfill(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillCounters delta,
            String checkpointJson,
            Instant now
    );

    Mono<SourceBackfillRun> finishBackfill(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillStatus status,
            String errorCode,
            String errorMessage,
            Instant now
    );
}
