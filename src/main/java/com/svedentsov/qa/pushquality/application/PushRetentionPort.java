package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.NormalizedRowPage;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ResourceCoordinates;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.SyncResult;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface PushRetentionPort {

    Mono<SyncResult> syncDueWork(Instant callerObservedAt, int limit);

    Mono<List<ClaimedWork>> claimBatch(
            String leaseOwner,
            Instant callerObservedAt,
            Duration leaseDuration,
            int limit
    );

    default Mono<ClaimedWork> claimNext(
            String leaseOwner,
            Instant callerObservedAt,
            Duration leaseDuration
    ) {
        return claimBatch(leaseOwner, callerObservedAt, leaseDuration, 1)
                .flatMap(claimed -> claimed.isEmpty()
                        ? Mono.empty()
                        : Mono.just(claimed.getFirst()));
    }

    Mono<Boolean> renewLease(
            ClaimedWork work,
            Instant callerObservedAt,
            Duration leaseDuration
    );

    Mono<PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot();

    Mono<ResourceCoordinates> loadResourceCoordinates(ClaimedWork work);

    Mono<Boolean> expireClaimedRunSource(
            ClaimedWork work,
            Instant callerObservedAt
    );

    Mono<Boolean> expireClaimedResource(
            ClaimedWork work,
            Instant callerObservedAt
    );

    Mono<NormalizedRowPage> loadNormalizedRowIds(
            ClaimedWork work,
            long afterRowNumber,
            int limit
    );

    Mono<Boolean> checkpoint(
            ClaimedWork work,
            WorkPhase phase,
            long cursor,
            Instant callerObservedAt,
            Duration renewedLeaseDuration
    );

    Mono<Boolean> finalizeClaimedDeletion(
            ClaimedWork work,
            Instant callerObservedAt
    );

    Mono<Boolean> complete(ClaimedWork work, Instant callerObservedAt);

    Mono<Boolean> retry(
            ClaimedWork work,
            String failureCode,
            Duration delay,
            Instant callerObservedAt
    );

    Mono<Boolean> runExists(UUID projectId, UUID runId);

    Mono<Boolean> isStagingLeaseActive(
            UUID projectId,
            UUID runId,
            UUID leaseToken
    );

    /**
     * Claims the singleton durable orphan-scan continuation. An empty result
     * means another worker owns the unexpired scan lease.
     */
    Mono<OrphanScanClaim> claimOrphanScan(
            String leaseOwner,
            Duration leaseDuration
    );

    /**
     * Persists the next exclusive continuation and releases the exact lease.
     * A {@code null} continuation wraps the deterministic traversal.
     */
    Mono<Boolean> checkpointOrphanScan(
            OrphanScanClaim claim,
            ArtifactOrphanCursor nextExclusive
    );

    /**
     * Releases the exact lease without advancing after a failed scan.
     */
    Mono<Boolean> releaseOrphanScan(OrphanScanClaim claim);

    Mono<Instant> databaseTime();

    record OrphanScanClaim(
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt,
            Instant databaseObservedAt,
            ArtifactOrphanCursor afterExclusive
    ) {

        public OrphanScanClaim {
            if (leaseOwner == null
                    || leaseOwner.isBlank()
                    || leaseOwner.length() > 160) {
                throw new IllegalArgumentException(
                        "Orphan scan leaseOwner is required and bounded"
                );
            }
            Objects.requireNonNull(leaseToken, "leaseToken");
            Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
            Objects.requireNonNull(
                    databaseObservedAt,
                    "databaseObservedAt"
            );
            if (!leaseExpiresAt.isAfter(databaseObservedAt)) {
                throw new IllegalArgumentException(
                        "Orphan scan lease must expire after database time"
                );
            }
        }
    }
}
