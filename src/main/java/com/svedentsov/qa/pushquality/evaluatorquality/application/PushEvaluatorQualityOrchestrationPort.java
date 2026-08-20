package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RunSlotStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/**
 * Durable lease/fencing boundary for comparison evidence runs.
 *
 * <p>A slot is the authority for exactly one source/side launch. The worker may
 * replay the deterministic launch key after a crash, while the dataset run
 * repository resolves the replay to the already-created run.</p>
 */
public interface PushEvaluatorQualityOrchestrationPort {

    record RunSlot(
        UUID id,
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        EvidenceSource source,
        ComparisonSide side,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID profilePublicationId,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String artifactDigest,
        String requestFingerprint,
        String idempotencyKeyHash,
        RunSlotStatus status,
        UUID testRunId,
        String leaseOwner,
        Instant leaseExpiresAt,
        long fencingToken,
        long aggregateRevision,
        int attempt,
        String failureCode
    ) {
    }

    Mono<RunSlot> claimNextReserved(
        String workerId,
        Instant now,
        Instant leaseExpiresAt
    );

    Mono<RunSlot> bindRun(
        UUID slotId,
        long fencingToken,
        String workerId,
        UUID runId,
        Instant now
    );

    Mono<RunSlot> failLaunch(
        UUID slotId,
        long fencingToken,
        String workerId,
        String failureCode,
        Instant now
    );

    /** Advances one QUEUED/RUNNING slot from its authoritative dataset run. */
    Mono<RunSlot> refreshNextActiveSlot(Instant now);

    /** Advances one comparison by exactly one legal lifecycle transition. */
    Mono<UUID> advanceNextComparison(Instant now);

    /** Reconciles a known comparison through all immediately available steps. */
    Mono<Void> reconcileComparison(UUID comparisonId, Instant now);
}
