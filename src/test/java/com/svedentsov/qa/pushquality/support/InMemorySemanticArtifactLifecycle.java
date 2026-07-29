package com.svedentsov.qa.pushquality.support;

import com.svedentsov.qa.pushquality.application
        .PushSemanticArtifactLifecyclePort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort;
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
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Test-only lifecycle with the same reserve-before-publish contract. */
public final class InMemorySemanticArtifactLifecycle
        implements PushSemanticArtifactLifecyclePort {

    private final PushSemanticBatchMetadataPort metadata;
    private final Map<UUID, ReservationState> reservations =
            new ConcurrentHashMap<>();

    public InMemorySemanticArtifactLifecycle(
            PushSemanticBatchMetadataPort metadata
    ) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public Mono<ArtifactReservation> reserve(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            Duration writeLease
    ) {
        ReservationState candidate = new ReservationState(
                coordinate,
                metadataId,
                UUID.randomUUID(),
                false
        );
        ReservationState state = reservations.compute(
                coordinate.artifactId(),
                (ignored, existing) -> existing == null
                        ? candidate
                        : existing
        );
        if (!state.coordinate().equals(coordinate)
                || !state.metadataId().equals(metadataId)) {
            return Mono.error(new IllegalStateException(
                    "test semantic reservation mismatch"
            ));
        }
        return Mono.just(state.available()
                ? new ArtifactReservation(
                coordinate,
                metadataId,
                null,
                null,
                true
        )
                : new ArtifactReservation(
                coordinate,
                metadataId,
                state.writeToken(),
                Instant.now().plus(writeLease),
                false
        ));
    }

    @Override
    public Mono<BatchMetadataWriteResult> commitBatch(
            ArtifactReservation reservation,
            PersistedSemanticBatch batch
    ) {
        return metadata.putBatchIfAbsent(batch)
                .doOnNext(ignored -> publish(reservation));
    }

    @Override
    public Mono<StageMetadataWriteResult> commitStageResult(
            ArtifactReservation reservation,
            PersistedSemanticStageResult result
    ) {
        return metadata.putStageResultIfAbsent(result)
                .doOnNext(ignored -> publish(reservation));
    }

    @Override
    public Mono<ArtifactDeleteClaim> claimCompensation(
            ArtifactReservation reservation,
            Optional<StoredSemanticArtifact> stored
    ) {
        reservations.remove(reservation.coordinate().artifactId());
        return Mono.empty();
    }

    @Override
    public Mono<Boolean> completeDeleteClaim(ArtifactDeleteClaim claim) {
        return Mono.just(true);
    }

    @Override
    public Mono<RetentionCleanupTarget> expireClaimed(ClaimedWork work) {
        return unsupported();
    }

    @Override
    public Mono<RetentionCleanupTarget> loadClaimed(ClaimedWork work) {
        return unsupported();
    }

    @Override
    public Mono<Boolean> finalizeClaimed(ClaimedWork work) {
        return unsupported();
    }

    @Override
    public Mono<OrphanScanClaim> claimOrphanScan(
            String leaseOwner,
            Duration leaseDuration
    ) {
        return Mono.empty();
    }

    @Override
    public Mono<ArtifactDeleteClaim> fenceOrphan(
            OrphanScanClaim scanClaim,
            SemanticArtifactOrphanCandidate candidate
    ) {
        return Mono.empty();
    }

    @Override
    public Mono<Boolean> checkpointOrphanScan(
            OrphanScanClaim claim,
            SemanticArtifactOrphanCursor nextExclusive
    ) {
        return Mono.just(true);
    }

    @Override
    public Mono<Boolean> releaseOrphanScan(OrphanScanClaim claim) {
        return Mono.just(true);
    }

    private void publish(ArtifactReservation reservation) {
        reservations.compute(
                reservation.coordinate().artifactId(),
                (ignored, state) -> {
                    if (state == null
                            || !state.writeToken().equals(
                            reservation.writeToken()
                    )) {
                        throw new IllegalStateException(
                                "test semantic publication fence was lost"
                        );
                    }
                    return new ReservationState(
                            state.coordinate(),
                            state.metadataId(),
                            state.writeToken(),
                            true
                    );
                }
        );
    }

    private static <T> Mono<T> unsupported() {
        return Mono.error(new UnsupportedOperationException(
                "test lifecycle does not implement retention"
        ));
    }

    private record ReservationState(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            UUID writeToken,
            boolean available
    ) {
    }
}
