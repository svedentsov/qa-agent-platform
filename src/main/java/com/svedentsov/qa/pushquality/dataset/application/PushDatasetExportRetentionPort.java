package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Dedicated, payload-free retention queue for dataset export artifacts.
 *
 * <p>This is intentionally separate from the generic evaluation retention
 * queue. Its only terminal mutation is removal of an already-expired artifact
 * payload from PostgreSQL; dataset revisions and export-job history remain
 * immutable.</p>
 */
public interface PushDatasetExportRetentionPort {

    Mono<ClaimedArtifact> claimNext(
        String leaseOwner,
        Instant observedAt,
        Duration leaseDuration
    );

    Mono<Boolean> renewLease(
        ClaimedArtifact claimed,
        Instant observedAt,
        Duration leaseDuration
    );

    Mono<Boolean> purge(ClaimedArtifact claimed, Instant observedAt);

    Mono<Boolean> retry(
        ClaimedArtifact claimed,
        Duration retryDelay,
        Instant observedAt
    );

    Mono<Boolean> fail(ClaimedArtifact claimed, Instant observedAt);

    /**
     * Reconciles abandoned final attempts after their exact lease has expired.
     * The bounded operation never purges payloads itself.
     */
    Mono<Integer> reconcileExpiredExhausted(int limit);

    Mono<QueueSnapshot> queueSnapshot();

    record ClaimedArtifact(
        UUID artifactId,
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        String leaseOwner,
        UUID leaseToken,
        int attemptCount
    ) {

        public ClaimedArtifact {
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(exportJobId, "exportJobId");
            leaseOwner = Objects.requireNonNull(leaseOwner, "leaseOwner")
                .trim();
            if (leaseOwner.isEmpty() || leaseOwner.length() > 255) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_RETENTION_OWNER_INVALID"
                );
            }
            Objects.requireNonNull(leaseToken, "leaseToken");
            if (attemptCount < 1 || attemptCount > 10) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_RETENTION_ATTEMPT_INVALID"
                );
            }
        }
    }
}
