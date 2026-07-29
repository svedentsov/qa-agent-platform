package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .BatchMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticBatch;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .PersistedSemanticStageResult;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort
        .StageMetadataWriteResult;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactPathCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Database-owned lifecycle for private semantic artifacts. Reservation always
 * precedes the filesystem write; metadata publication and availability are one
 * transaction, while cleanup requires an immutable fencing token.
 */
public interface PushSemanticArtifactLifecyclePort {

    Mono<ArtifactReservation> reserve(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            Duration writeLease
    );

    Mono<BatchMetadataWriteResult> commitBatch(
            ArtifactReservation reservation,
            PersistedSemanticBatch batch
    );

    Mono<StageMetadataWriteResult> commitStageResult(
            ArtifactReservation reservation,
            PersistedSemanticStageResult result
    );

    Mono<ArtifactDeleteClaim> claimCompensation(
            ArtifactReservation reservation,
            Optional<StoredSemanticArtifact> stored
    );

    Mono<Boolean> completeDeleteClaim(ArtifactDeleteClaim claim);

    Mono<RetentionCleanupTarget> expireClaimed(ClaimedWork work);

    Mono<RetentionCleanupTarget> loadClaimed(ClaimedWork work);

    Mono<Boolean> finalizeClaimed(ClaimedWork work);

    Mono<OrphanScanClaim> claimOrphanScan(
            String leaseOwner,
            Duration leaseDuration
    );

    Mono<ArtifactDeleteClaim> fenceOrphan(
            OrphanScanClaim scanClaim,
            SemanticArtifactOrphanCandidate candidate
    );

    Mono<Boolean> checkpointOrphanScan(
            OrphanScanClaim claim,
            SemanticArtifactOrphanCursor nextExclusive
    );

    Mono<Boolean> releaseOrphanScan(OrphanScanClaim claim);

    record ArtifactReservation(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            UUID writeToken,
            Instant leaseExpiresAt,
            boolean replay
    ) {

        public ArtifactReservation {
            Objects.requireNonNull(coordinate, "coordinate");
            Objects.requireNonNull(metadataId, "metadataId");
            if (replay) {
                if (writeToken != null || leaseExpiresAt != null) {
                    throw new IllegalArgumentException(
                            "Replay reservation cannot own a write lease"
                    );
                }
            } else {
                Objects.requireNonNull(writeToken, "writeToken");
                Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
            }
        }
    }

    record ArtifactDeleteClaim(
            SemanticArtifactPathCoordinate coordinate,
            UUID deleteToken,
            Instant databaseObservedAt
    ) {

        public ArtifactDeleteClaim {
            Objects.requireNonNull(coordinate, "coordinate");
            Objects.requireNonNull(deleteToken, "deleteToken");
            Objects.requireNonNull(
                    databaseObservedAt,
                    "databaseObservedAt"
            );
        }
    }

    record RetentionCleanupTarget(
            SemanticArtifactPathCoordinate coordinate,
            Instant databaseObservedAt
    ) {

        public RetentionCleanupTarget {
            Objects.requireNonNull(coordinate, "coordinate");
            Objects.requireNonNull(
                    databaseObservedAt,
                    "databaseObservedAt"
            );
        }
    }

    record OrphanScanClaim(
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt,
            Instant databaseObservedAt,
            SemanticArtifactOrphanCursor afterExclusive
    ) {

        public OrphanScanClaim {
            if (leaseOwner == null
                    || leaseOwner.isBlank()
                    || leaseOwner.length() > 160) {
                throw new IllegalArgumentException(
                        "Semantic orphan leaseOwner is required and bounded"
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
                        "Semantic orphan scan lease must be live"
                );
            }
        }
    }
}
