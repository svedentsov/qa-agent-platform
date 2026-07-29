package com.svedentsov.qa.pushquality.infrastructure;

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
        .SemanticArtifactKind;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCandidate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .SemanticArtifactPathCoordinate;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort
        .StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL control plane for semantic artifact reservation, publication,
 * logical expiry, compensation and namespace orphan fencing.
 */
@Repository
public class PostgresPushSemanticArtifactLifecycleRepository
        implements PushSemanticArtifactLifecyclePort {

    private static final int MIN_LEASE_SECONDS = 5;
    private static final int MAX_LEASE_SECONDS = 300;
    private static final String ORPHAN_SCAN_KEY =
            "push-semantic-filesystem-orphans-v1";

    private final DatabaseClient database;
    private final PushSemanticBatchMetadataPort metadata;
    private final TransactionalOperator transactions;

    public PostgresPushSemanticArtifactLifecycleRepository(
            DatabaseClient database,
            PushSemanticBatchMetadataPort metadata,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
    }

    @Override
    public Mono<ArtifactReservation> reserve(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            Duration writeLease
    ) {
        Objects.requireNonNull(coordinate, "coordinate");
        Objects.requireNonNull(metadataId, "metadataId");
        int leaseSeconds = leaseSeconds(writeLease);
        UUID candidateToken = UUID.randomUUID();
        Mono<ArtifactReservation> reservation = insertReservation(
                        coordinate,
                        metadataId,
                        candidateToken,
                        leaseSeconds
                )
                .then(lockManifest(coordinate.artifactId()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic artifact reservation is unavailable"
                )))
                .flatMap(manifest -> reserveLocked(
                        manifest,
                        coordinate,
                        metadataId,
                        candidateToken,
                        leaseSeconds
                ));
        return reservation.as(transactions::transactional);
    }

    @Override
    public Mono<BatchMetadataWriteResult> commitBatch(
            ArtifactReservation reservation,
            PersistedSemanticBatch batch
    ) {
        Objects.requireNonNull(reservation, "reservation");
        Objects.requireNonNull(batch, "batch");
        requireWritable(reservation);
        requireBatchBinding(reservation, batch);
        Mono<BatchMetadataWriteResult> commit = lockManifest(
                        reservation.coordinate().artifactId()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic artifact reservation disappeared"
                )))
                .flatMap(manifest -> publishManifest(
                        manifest,
                        reservation,
                        batch.artifact()
                ))
                .then(metadata.putBatchIfAbsent(batch));
        return commit.as(transactions::transactional);
    }

    @Override
    public Mono<StageMetadataWriteResult> commitStageResult(
            ArtifactReservation reservation,
            PersistedSemanticStageResult result
    ) {
        Objects.requireNonNull(reservation, "reservation");
        Objects.requireNonNull(result, "result");
        requireWritable(reservation);
        requireStageResultBinding(reservation, result);
        Mono<StageMetadataWriteResult> commit = lockManifest(
                        reservation.coordinate().artifactId()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic artifact reservation disappeared"
                )))
                .flatMap(manifest -> publishManifest(
                        manifest,
                        reservation,
                        result.artifact()
                ))
                .then(metadata.putStageResultIfAbsent(result));
        return commit.as(transactions::transactional);
    }

    @Override
    public Mono<ArtifactDeleteClaim> claimCompensation(
            ArtifactReservation reservation,
            Optional<StoredSemanticArtifact> stored
    ) {
        Objects.requireNonNull(reservation, "reservation");
        Objects.requireNonNull(stored, "stored");
        requireWritable(reservation);
        UUID deleteToken = UUID.randomUUID();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET lifecycle_status = 'DELETE_PENDING',
                               artifact_plaintext_sha256 =
                                   COALESCE(
                                       :artifactDigest,
                                       artifact_plaintext_sha256
                                   ),
                               artifact_plaintext_bytes =
                                   COALESCE(
                                       :artifactBytes,
                                       artifact_plaintext_bytes
                                   ),
                               write_token = NULL,
                               write_lease_expires_at = NULL,
                               delete_token = :deleteToken,
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND artifact_kind = :artifactKind
                           AND lifecycle_status = 'RESERVED'
                           AND write_token = :writeToken
                        RETURNING project_id, run_id, artifact_kind,
                                  artifact_id, delete_token,
                                  clock_timestamp() AS database_observed_at
                        """)
                .bind("deleteToken", deleteToken)
                .bind("artifactId", reservation.coordinate().artifactId())
                .bind("projectId", reservation.coordinate().projectId())
                .bind("runId", reservation.coordinate().runId())
                .bind(
                        "artifactKind",
                        reservation.coordinate().kind().name()
                )
                .bind("writeToken", reservation.writeToken());
        if (stored.isPresent()) {
            statement = statement
                    .bind(
                            "artifactDigest",
                            stored.orElseThrow().plaintextSha256()
                    )
                    .bind(
                            "artifactBytes",
                            stored.orElseThrow().plaintextBytes()
                    );
        } else {
            statement = statement
                    .bindNull("artifactDigest", String.class)
                    .bindNull("artifactBytes", Integer.class);
        }
        return statement.map((row, ignored) -> deleteClaim(row)).one();
    }

    @Override
    public Mono<Boolean> completeDeleteClaim(ArtifactDeleteClaim claim) {
        Objects.requireNonNull(claim, "claim");
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET lifecycle_status = 'DELETED',
                               delete_token = NULL,
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND artifact_kind = :artifactKind
                           AND lifecycle_status IN (
                               'DELETE_PENDING', 'ORPHAN_FENCED'
                           )
                           AND delete_token = :deleteToken
                        """)
                .bind("artifactId", claim.coordinate().artifactId())
                .bind("projectId", claim.coordinate().projectId())
                .bind("runId", claim.coordinate().runId())
                .bind("artifactKind", claim.coordinate().kind().name())
                .bind("deleteToken", claim.deleteToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<RetentionCleanupTarget> expireClaimed(ClaimedWork work) {
        requireSemanticWork(work);
        Mono<RetentionCleanupTarget> expiry = lockClaimedManifest(work)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic retention lease was lost"
                )))
                .flatMap(claimed -> {
                    if (claimed.phase() != WorkPhase.DISCOVERED) {
                        return Mono.error(new IllegalStateException(
                                "semantic retention discovery phase is invalid"
                        ));
                    }
                    requireRetentionEligibility(claimed.manifest());
                    return expireManifest(claimed.manifest())
                            .then(expireBatch(claimed.manifest()))
                            .then(markSourceExpired(work))
                            .thenReturn(target(claimed.manifest()));
                });
        return expiry.as(transactions::transactional);
    }

    @Override
    public Mono<RetentionCleanupTarget> loadClaimed(ClaimedWork work) {
        requireSemanticWork(work);
        return lockClaimedManifest(work)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic retention lease was lost"
                )))
                .flatMap(claimed -> {
                    if (claimed.phase() != WorkPhase.SOURCE_EXPIRED
                            || !deletable(claimed.manifest().status())) {
                        return Mono.error(new IllegalStateException(
                                "semantic artifact is not logically expired"
                        ));
                    }
                    return Mono.just(target(claimed.manifest()));
                });
    }

    @Override
    public Mono<Boolean> finalizeClaimed(ClaimedWork work) {
        requireSemanticWork(work);
        Mono<Boolean> completion = lockClaimedManifest(work)
                .flatMap(claimed -> {
                    if (claimed.phase() != WorkPhase.ARTIFACT_DELETED
                            || !deletable(claimed.manifest().status())) {
                        return Mono.error(new IllegalStateException(
                                "semantic artifact deletion was not checkpointed"
                        ));
                    }
                    return markManifestDeleted(claimed.manifest())
                            .then(markResourceDeleted(work));
                })
                .defaultIfEmpty(false);
        return completion.as(transactions::transactional);
    }

    @Override
    public Mono<OrphanScanClaim> claimOrphanScan(
            String leaseOwner,
            Duration leaseDuration
    ) {
        String owner = leaseOwner(leaseOwner);
        int leaseSeconds = leaseSeconds(leaseDuration);
        return database.sql("""
                        UPDATE push_retention_orphan_scan
                           SET lease_owner = :leaseOwner,
                               lease_token = gen_random_uuid(),
                               lease_expires_at = clock_timestamp()
                                   + (:leaseSeconds * INTERVAL '1 second'),
                               updated_at = clock_timestamp()
                         WHERE scan_key = :scanKey
                           AND (
                               lease_token IS NULL
                               OR lease_expires_at <= clock_timestamp()
                           )
                        RETURNING cursor_key, lease_token,
                                  lease_expires_at,
                                  clock_timestamp() AS database_observed_at
                        """)
                .bind("leaseOwner", owner)
                .bind("leaseSeconds", leaseSeconds)
                .bind("scanKey", ORPHAN_SCAN_KEY)
                .map((row, ignored) -> {
                    String cursor = row.get("cursor_key", String.class);
                    return new OrphanScanClaim(
                            owner,
                            required(row.get("lease_token"), UUID.class),
                            instant(row.get("lease_expires_at")),
                            instant(row.get("database_observed_at")),
                            cursor == null
                                    ? null
                                    : new SemanticArtifactOrphanCursor(cursor)
                    );
                })
                .one();
    }

    @Override
    public Mono<ArtifactDeleteClaim> fenceOrphan(
            OrphanScanClaim scanClaim,
            SemanticArtifactOrphanCandidate candidate
    ) {
        Objects.requireNonNull(scanClaim, "scanClaim");
        Objects.requireNonNull(candidate, "candidate");
        UUID deleteToken = UUID.randomUUID();
        Mono<ArtifactDeleteClaim> fencing = lockLiveOrphanScan(scanClaim)
                .flatMap(observedAt -> {
                    if (candidate.lastModifiedAt().isAfter(
                            scanClaim.databaseObservedAt()
                    )) {
                        return Mono.error(new IllegalArgumentException(
                                "semantic orphan candidate is newer than its scan"
                        ));
                    }
                    return insertOrphanFence(
                                    candidate,
                                    deleteToken,
                                    observedAt
                            )
                            .flatMap(inserted -> inserted == 1
                                    ? loadDeleteClaim(
                                    candidate.coordinate(),
                                    deleteToken
                            )
                                    : reclaimOrphanFence(
                                    candidate,
                                    deleteToken
                            ));
                });
        return fencing.as(transactions::transactional);
    }

    @Override
    public Mono<Boolean> checkpointOrphanScan(
            OrphanScanClaim claim,
            SemanticArtifactOrphanCursor nextExclusive
    ) {
        Objects.requireNonNull(claim, "claim");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_retention_orphan_scan
                           SET cursor_key = :cursorKey,
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               updated_at = clock_timestamp()
                         WHERE scan_key = :scanKey
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("scanKey", ORPHAN_SCAN_KEY)
                .bind("leaseOwner", claim.leaseOwner())
                .bind("leaseToken", claim.leaseToken());
        statement = nextExclusive == null
                ? statement.bindNull("cursorKey", String.class)
                : statement.bind("cursorKey", nextExclusive.value());
        return statement.fetch().rowsUpdated().map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> releaseOrphanScan(OrphanScanClaim claim) {
        Objects.requireNonNull(claim, "claim");
        return database.sql("""
                        UPDATE push_retention_orphan_scan
                           SET lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               updated_at = clock_timestamp()
                         WHERE scan_key = :scanKey
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                        """)
                .bind("scanKey", ORPHAN_SCAN_KEY)
                .bind("leaseOwner", claim.leaseOwner())
                .bind("leaseToken", claim.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    private Mono<Long> insertReservation(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            UUID writeToken,
            int leaseSeconds
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_semantic_artifact_manifests (
                            artifact_id, project_id, run_id, artifact_kind,
                            metadata_id, semantic_batch_id,
                            semantic_task_type, stage_attempt_id,
                            retention_deadline, lifecycle_status,
                            artifact_locator, write_token,
                            write_lease_expires_at, created_at, updated_at
                        )
                        SELECT :artifactId, :projectId, :runId,
                               :artifactKind, :metadataId,
                               :semanticBatchId, :taskType,
                               :stageAttemptId, :retentionDeadline,
                               'RESERVED', :artifactLocator, :writeToken,
                               clock_timestamp()
                                   + (:leaseSeconds * INTERVAL '1 second'),
                               clock_timestamp(), clock_timestamp()
                          FROM push_evaluation_runs run
                         WHERE run.id = :runId
                           AND run.project_id = :projectId
                           AND run.deleted_at IS NULL
                           AND run.source_state <> 'DELETED'
                           AND :retentionDeadline > clock_timestamp()
                        ON CONFLICT (artifact_id) DO NOTHING
                        """)
                .bind("artifactId", coordinate.artifactId())
                .bind("projectId", coordinate.projectId())
                .bind("runId", coordinate.runId())
                .bind("artifactKind", coordinate.kind().name())
                .bind("metadataId", metadataId)
                .bind("semanticBatchId", coordinate.semanticBatchId())
                .bind("taskType", coordinate.taskType().name())
                .bind("retentionDeadline", timestamp(
                        coordinate.retentionDeadline()
                ))
                .bind("artifactLocator", coordinate.pathCoordinate().locator())
                .bind("writeToken", writeToken)
                .bind("leaseSeconds", leaseSeconds);
        statement = coordinate.stageAttemptId() == null
                ? statement.bindNull("stageAttemptId", UUID.class)
                : statement.bind(
                        "stageAttemptId",
                        coordinate.stageAttemptId()
                );
        return statement.fetch()
                .rowsUpdated();
    }

    private Mono<ArtifactReservation> reserveLocked(
            Manifest manifest,
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            UUID candidateToken,
            int leaseSeconds
    ) {
        requireBinding(manifest, coordinate, metadataId);
        if (manifest.runDeleted()
                || !manifest.databaseObservedAt().isBefore(
                manifest.retentionDeadline()
        )) {
            return Mono.error(new IllegalStateException(
                    "semantic artifact retention is already due"
            ));
        }
        if (manifest.status() == LifecycleStatus.AVAILABLE) {
            return Mono.just(new ArtifactReservation(
                    coordinate,
                    metadataId,
                    null,
                    null,
                    true
            ));
        }
        if (manifest.status() != LifecycleStatus.RESERVED) {
            return Mono.error(new IllegalStateException(
                    "semantic artifact id is no longer writable"
            ));
        }
        if (candidateToken.equals(manifest.writeToken())) {
            return Mono.just(writableReservation(
                    coordinate,
                    metadataId,
                    manifest
            ));
        }
        if (manifest.writeLeaseExpiresAt().isAfter(
                manifest.databaseObservedAt()
        )) {
            return Mono.error(new IllegalStateException(
                    "semantic artifact reservation is busy"
            ));
        }
        return takeoverReservation(
                        coordinate.artifactId(),
                        candidateToken,
                        leaseSeconds
                )
                .flatMap(updated -> updated == 1
                        ? lockManifest(coordinate.artifactId())
                        : Mono.error(new IllegalStateException(
                        "semantic artifact reservation fence was lost"
                )))
                .map(reclaimed -> writableReservation(
                        coordinate,
                        metadataId,
                        reclaimed
                ));
    }

    private Mono<Long> takeoverReservation(
            UUID artifactId,
            UUID writeToken,
            int leaseSeconds
    ) {
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET write_token = :writeToken,
                               write_lease_expires_at = clock_timestamp()
                                   + (:leaseSeconds * INTERVAL '1 second'),
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND lifecycle_status = 'RESERVED'
                           AND write_lease_expires_at <= clock_timestamp()
                        """)
                .bind("writeToken", writeToken)
                .bind("leaseSeconds", leaseSeconds)
                .bind("artifactId", artifactId)
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> publishManifest(
            Manifest manifest,
            ArtifactReservation reservation,
            StoredSemanticArtifact stored
    ) {
        requireBinding(
                manifest,
                reservation.coordinate(),
                reservation.metadataId()
        );
        if (manifest.status() != LifecycleStatus.RESERVED
                || !reservation.writeToken().equals(manifest.writeToken())
                || !manifest.writeLeaseExpiresAt().isAfter(
                manifest.databaseObservedAt()
        )
                || manifest.runDeleted()
                || !manifest.databaseObservedAt().isBefore(
                manifest.retentionDeadline()
        )) {
            return Mono.error(new IllegalStateException(
                    "semantic artifact publication fence was lost"
            ));
        }
        if (!stored.locator().equals(manifest.locator())) {
            return Mono.error(new IllegalArgumentException(
                    "semantic artifact locator does not match its reservation"
            ));
        }
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET lifecycle_status = 'AVAILABLE',
                               artifact_plaintext_sha256 = :artifactDigest,
                               artifact_plaintext_bytes = :artifactBytes,
                               write_token = NULL,
                               write_lease_expires_at = NULL,
                               metadata_committed_at = clock_timestamp(),
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND lifecycle_status = 'RESERVED'
                           AND write_token = :writeToken
                           AND write_lease_expires_at > clock_timestamp()
                        """)
                .bind("artifactDigest", stored.plaintextSha256())
                .bind("artifactBytes", stored.plaintextBytes())
                .bind("artifactId", reservation.coordinate().artifactId())
                .bind("writeToken", reservation.writeToken())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                        "semantic artifact publication fence was lost"
                )));
    }

    private Mono<Manifest> lockManifest(UUID artifactId) {
        return database.sql("""
                        SELECT manifest.artifact_id,
                               manifest.project_id,
                               manifest.run_id,
                               manifest.artifact_kind,
                               manifest.metadata_id,
                               manifest.semantic_batch_id,
                               manifest.semantic_task_type,
                               manifest.stage_attempt_id,
                               manifest.retention_deadline,
                               manifest.lifecycle_status,
                               manifest.artifact_locator,
                               manifest.artifact_plaintext_sha256,
                               manifest.artifact_plaintext_bytes,
                               manifest.write_token,
                               manifest.write_lease_expires_at,
                               manifest.delete_token,
                               clock_timestamp() AS database_observed_at,
                               CASE
                                   WHEN run.id IS NULL THEN TRUE
                                   ELSE run.deleted_at IS NOT NULL
                                       OR run.source_state = 'DELETED'
                               END AS run_deleted
                          FROM push_semantic_artifact_manifests manifest
                          LEFT JOIN push_evaluation_runs run
                            ON run.id = manifest.run_id
                           AND run.project_id = manifest.project_id
                         WHERE manifest.artifact_id = :artifactId
                         FOR UPDATE OF manifest
                        """)
                .bind("artifactId", artifactId)
                .map((row, ignored) -> manifest(row))
                .one();
    }

    private Mono<ClaimedManifest> lockClaimedManifest(ClaimedWork work) {
        return database.sql("""
                        SELECT manifest.artifact_id,
                               manifest.project_id,
                               manifest.run_id,
                               manifest.artifact_kind,
                               manifest.metadata_id,
                               manifest.semantic_batch_id,
                               manifest.semantic_task_type,
                               manifest.stage_attempt_id,
                               manifest.retention_deadline,
                               manifest.lifecycle_status,
                               manifest.artifact_locator,
                               manifest.artifact_plaintext_sha256,
                               manifest.artifact_plaintext_bytes,
                               manifest.write_token,
                               manifest.write_lease_expires_at,
                               manifest.delete_token,
                               work.phase,
                               clock_timestamp() AS database_observed_at,
                               run.deleted_at IS NOT NULL
                                   OR run.source_state = 'DELETED'
                                   AS run_deleted
                          FROM push_retention_work work
                          JOIN push_semantic_artifact_manifests manifest
                            ON manifest.artifact_id = work.resource_id
                           AND manifest.project_id = work.project_id
                           AND manifest.run_id = work.run_id
                          JOIN push_evaluation_runs run
                            ON run.id = work.run_id
                           AND run.project_id = work.project_id
                         WHERE work.id = :workId
                           AND work.project_id = :projectId
                           AND work.run_id = :runId
                           AND work.resource_id = :artifactId
                           AND work.work_type = :workType
                           AND work.status = 'CLAIMED'
                           AND work.lease_owner = :leaseOwner
                           AND work.lease_token = :leaseToken
                           AND work.lease_expires_at > clock_timestamp()
                         FOR UPDATE OF work, manifest
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .bind("artifactId", work.resourceId())
                .bind("workType", work.workType().name())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .map((row, ignored) -> {
                    Manifest manifest = manifest(row);
                    requireKind(work.workType(), manifest.kind());
                    return new ClaimedManifest(
                            manifest,
                            WorkPhase.valueOf(text(row.get("phase")))
                    );
                })
                .one();
    }

    private Mono<Void> expireManifest(Manifest manifest) {
        if (manifest.status() != LifecycleStatus.RESERVED
                && manifest.status() != LifecycleStatus.AVAILABLE) {
            return Mono.empty();
        }
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET lifecycle_status = 'EXPIRED',
                               write_token = NULL,
                               write_lease_expires_at = NULL,
                               delete_token = NULL,
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND lifecycle_status = :currentStatus
                        """)
                .bind("artifactId", manifest.artifactId())
                .bind("currentStatus", manifest.status().name())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                        "semantic artifact expiry fence was lost"
                )));
    }

    private Mono<Void> expireBatch(Manifest manifest) {
        if (manifest.semanticBatchId() == null) {
            return Mono.empty();
        }
        return database.sql("""
                        UPDATE push_semantic_batches
                           SET status = 'EXPIRED',
                               updated_at = clock_timestamp()
                         WHERE id = :semanticBatchId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND status <> 'EXPIRED'
                        """)
                .bind("semanticBatchId", manifest.semanticBatchId())
                .bind("projectId", manifest.projectId())
                .bind("runId", manifest.runId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> markSourceExpired(ClaimedWork work) {
        return updateWorkPhase(
                work,
                WorkPhase.DISCOVERED,
                WorkPhase.SOURCE_EXPIRED
        );
    }

    private Mono<Boolean> markResourceDeleted(ClaimedWork work) {
        return updateWorkPhase(
                        work,
                        WorkPhase.ARTIFACT_DELETED,
                        WorkPhase.RESOURCE_DELETED
                )
                .thenReturn(true);
    }

    private Mono<Void> updateWorkPhase(
            ClaimedWork work,
            WorkPhase expected,
            WorkPhase target
    ) {
        return database.sql("""
                        UPDATE push_retention_work
                           SET phase = :targetPhase,
                               updated_at = clock_timestamp()
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND phase = :expectedPhase
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("targetPhase", target.name())
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("expectedPhase", expected.name())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                        "semantic retention work fence was lost"
                )));
    }

    private Mono<Void> markManifestDeleted(Manifest manifest) {
        if (manifest.status() == LifecycleStatus.DELETED) {
            return Mono.empty();
        }
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests
                           SET lifecycle_status = 'DELETED',
                               write_token = NULL,
                               write_lease_expires_at = NULL,
                               delete_token = NULL,
                               updated_at = clock_timestamp()
                         WHERE artifact_id = :artifactId
                           AND lifecycle_status = :currentStatus
                        """)
                .bind("artifactId", manifest.artifactId())
                .bind("currentStatus", manifest.status().name())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                        "semantic artifact finalization fence was lost"
                )));
    }

    private Mono<Instant> lockLiveOrphanScan(OrphanScanClaim claim) {
        return database.sql("""
                        SELECT clock_timestamp() AS database_observed_at
                          FROM push_retention_orphan_scan
                         WHERE scan_key = :scanKey
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                         FOR UPDATE
                        """)
                .bind("scanKey", ORPHAN_SCAN_KEY)
                .bind("leaseOwner", claim.leaseOwner())
                .bind("leaseToken", claim.leaseToken())
                .map((row, ignored) -> instant(
                        row.get("database_observed_at")
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic orphan scan lease was lost"
                )));
    }

    private Mono<Long> insertOrphanFence(
            SemanticArtifactOrphanCandidate candidate,
            UUID deleteToken,
            Instant observedAt
    ) {
        SemanticArtifactPathCoordinate coordinate = candidate.coordinate();
        return database.sql("""
                        INSERT INTO push_semantic_artifact_manifests (
                            artifact_id, project_id, run_id, artifact_kind,
                            retention_deadline, lifecycle_status,
                            artifact_locator, delete_token,
                            created_at, updated_at
                        )
                        SELECT :artifactId, :projectId, :runId,
                               :artifactKind, :observedAt,
                               'ORPHAN_FENCED', :artifactLocator,
                               :deleteToken, :observedAt, :observedAt
                         WHERE NOT EXISTS (
                                   SELECT 1
                                     FROM push_semantic_batches batch
                                    WHERE batch.artifact_id = :artifactId
                               )
                           AND NOT EXISTS (
                                   SELECT 1
                                     FROM push_semantic_stage_results result
                                    WHERE result.artifact_id = :artifactId
                               )
                        ON CONFLICT (artifact_id) DO NOTHING
                        """)
                .bind("artifactId", coordinate.artifactId())
                .bind("projectId", coordinate.projectId())
                .bind("runId", coordinate.runId())
                .bind("artifactKind", coordinate.kind().name())
                .bind("observedAt", timestamp(observedAt))
                .bind("artifactLocator", coordinate.locator())
                .bind("deleteToken", deleteToken)
                .fetch()
                .rowsUpdated();
    }

    private Mono<ArtifactDeleteClaim> reclaimOrphanFence(
            SemanticArtifactOrphanCandidate candidate,
            UUID deleteToken
    ) {
        SemanticArtifactPathCoordinate coordinate = candidate.coordinate();
        return database.sql("""
                        UPDATE push_semantic_artifact_manifests manifest
                           SET lifecycle_status = 'ORPHAN_FENCED',
                               delete_token = CASE
                                   WHEN manifest.lifecycle_status = 'DELETED'
                                       THEN :deleteToken
                                   ELSE manifest.delete_token
                               END,
                               updated_at = clock_timestamp()
                         WHERE manifest.artifact_id = :artifactId
                           AND manifest.project_id = :projectId
                           AND manifest.run_id = :runId
                           AND manifest.artifact_kind = :artifactKind
                           AND manifest.metadata_id IS NULL
                           AND manifest.lifecycle_status IN (
                               'ORPHAN_FENCED', 'DELETED'
                           )
                           AND NOT EXISTS (
                               SELECT 1
                                 FROM push_semantic_batches batch
                                WHERE batch.artifact_id = manifest.artifact_id
                           )
                           AND NOT EXISTS (
                               SELECT 1
                                 FROM push_semantic_stage_results result
                                WHERE result.artifact_id = manifest.artifact_id
                           )
                        RETURNING project_id, run_id, artifact_kind,
                                  artifact_id, delete_token,
                                  clock_timestamp() AS database_observed_at
                        """)
                .bind("deleteToken", deleteToken)
                .bind("artifactId", coordinate.artifactId())
                .bind("projectId", coordinate.projectId())
                .bind("runId", coordinate.runId())
                .bind("artifactKind", coordinate.kind().name())
                .map((row, ignored) -> deleteClaim(row))
                .one();
    }

    private Mono<ArtifactDeleteClaim> loadDeleteClaim(
            SemanticArtifactPathCoordinate coordinate,
            UUID deleteToken
    ) {
        return database.sql("""
                        SELECT project_id, run_id, artifact_kind,
                               artifact_id, delete_token,
                               clock_timestamp() AS database_observed_at
                          FROM push_semantic_artifact_manifests
                         WHERE artifact_id = :artifactId
                           AND project_id = :projectId
                           AND run_id = :runId
                           AND artifact_kind = :artifactKind
                           AND lifecycle_status = 'ORPHAN_FENCED'
                           AND delete_token = :deleteToken
                        """)
                .bind("artifactId", coordinate.artifactId())
                .bind("projectId", coordinate.projectId())
                .bind("runId", coordinate.runId())
                .bind("artifactKind", coordinate.kind().name())
                .bind("deleteToken", deleteToken)
                .map((row, ignored) -> deleteClaim(row))
                .one();
    }

    private static ArtifactReservation writableReservation(
            SemanticArtifactCoordinate coordinate,
            UUID metadataId,
            Manifest manifest
    ) {
        return new ArtifactReservation(
                coordinate,
                metadataId,
                manifest.writeToken(),
                manifest.writeLeaseExpiresAt(),
                false
        );
    }

    private static void requireBinding(
            Manifest manifest,
            SemanticArtifactCoordinate coordinate,
            UUID metadataId
    ) {
        if (!manifest.artifactId().equals(coordinate.artifactId())
                || !manifest.projectId().equals(coordinate.projectId())
                || !manifest.runId().equals(coordinate.runId())
                || manifest.kind() != coordinate.kind()
                || !Objects.equals(manifest.metadataId(), metadataId)
                || !Objects.equals(
                manifest.semanticBatchId(),
                coordinate.semanticBatchId()
        )
                || manifest.taskType() != coordinate.taskType()
                || !Objects.equals(
                manifest.stageAttemptId(),
                coordinate.stageAttemptId()
        )
                || !manifest.retentionDeadline().equals(
                coordinate.retentionDeadline()
        )
                || !manifest.locator().equals(
                coordinate.pathCoordinate().locator()
        )) {
            throw new IllegalStateException(
                    "semantic artifact reservation binding mismatch"
            );
        }
    }

    private static void requireBatchBinding(
            ArtifactReservation reservation,
            PersistedSemanticBatch batch
    ) {
        SemanticArtifactCoordinate coordinate = reservation.coordinate();
        if (coordinate.kind() != SemanticArtifactKind.BATCH_INPUT
                || !reservation.metadataId().equals(batch.semanticBatchId())
                || !coordinate.projectId().equals(batch.projectId())
                || !coordinate.runId().equals(batch.runId())
                || !coordinate.semanticBatchId().equals(
                batch.semanticBatchId()
        )
                || !coordinate.artifactId().equals(batch.artifactId())
                || coordinate.taskType() != batch.taskType()
                || !coordinate.retentionDeadline().equals(
                batch.retentionDeadline()
        )) {
            throw new IllegalArgumentException(
                    "semantic batch publication binding mismatch"
            );
        }
    }

    private static void requireStageResultBinding(
            ArtifactReservation reservation,
            PersistedSemanticStageResult result
    ) {
        SemanticArtifactCoordinate coordinate = reservation.coordinate();
        if (coordinate.kind() != SemanticArtifactKind.STAGE_RESULT
                || !reservation.metadataId().equals(result.stageResultId())
                || !coordinate.projectId().equals(result.projectId())
                || !coordinate.runId().equals(result.runId())
                || !coordinate.semanticBatchId().equals(
                result.semanticBatchId()
        )
                || !coordinate.artifactId().equals(result.artifactId())
                || !coordinate.stageAttemptId().equals(
                result.stageAttemptId()
        )
                || coordinate.taskType() != result.taskType()) {
            throw new IllegalArgumentException(
                    "semantic stage-result publication binding mismatch"
            );
        }
    }

    private static void requireWritable(ArtifactReservation reservation) {
        if (reservation.replay()) {
            throw new IllegalArgumentException(
                    "replay reservation cannot publish metadata"
            );
        }
    }

    private static void requireRetentionEligibility(Manifest manifest) {
        boolean eligible = switch (manifest.status()) {
            case AVAILABLE -> manifest.runDeleted()
                    || !manifest.databaseObservedAt().isBefore(
                    manifest.retentionDeadline()
            );
            case RESERVED -> !manifest.writeLeaseExpiresAt().isAfter(
                    manifest.databaseObservedAt()
            );
            case EXPIRED, DELETE_PENDING, ORPHAN_FENCED, DELETED -> true;
        };
        if (!eligible) {
            throw new IllegalStateException(
                    "semantic artifact is not due for retention"
            );
        }
    }

    private static boolean deletable(LifecycleStatus status) {
        return status == LifecycleStatus.EXPIRED
                || status == LifecycleStatus.DELETE_PENDING
                || status == LifecycleStatus.ORPHAN_FENCED
                || status == LifecycleStatus.DELETED;
    }

    private static void requireSemanticWork(ClaimedWork work) {
        Objects.requireNonNull(work, "work");
        if (work.workType() != WorkType.SEMANTIC_BATCH_INPUT
                && work.workType() != WorkType.SEMANTIC_STAGE_RESULT) {
            throw new IllegalArgumentException(
                    "retention work is not a semantic artifact"
            );
        }
    }

    private static void requireKind(
            WorkType workType,
            SemanticArtifactKind kind
    ) {
        boolean matching = workType == WorkType.SEMANTIC_BATCH_INPUT
                ? kind == SemanticArtifactKind.BATCH_INPUT
                : workType == WorkType.SEMANTIC_STAGE_RESULT
                && kind == SemanticArtifactKind.STAGE_RESULT;
        if (!matching) {
            throw new IllegalStateException(
                    "semantic retention work kind mismatch"
            );
        }
    }

    private static RetentionCleanupTarget target(Manifest manifest) {
        return new RetentionCleanupTarget(
                new SemanticArtifactPathCoordinate(
                        manifest.projectId(),
                        manifest.runId(),
                        manifest.kind(),
                        manifest.artifactId()
                ),
                manifest.databaseObservedAt()
        );
    }

    private static ArtifactDeleteClaim deleteClaim(
            io.r2dbc.spi.Row row
    ) {
        return new ArtifactDeleteClaim(
                new SemanticArtifactPathCoordinate(
                        required(row.get("project_id"), UUID.class),
                        required(row.get("run_id"), UUID.class),
                        SemanticArtifactKind.valueOf(text(
                                row.get("artifact_kind")
                        )),
                        required(row.get("artifact_id"), UUID.class)
                ),
                required(row.get("delete_token"), UUID.class),
                instant(row.get("database_observed_at"))
        );
    }

    private static Manifest manifest(io.r2dbc.spi.Row row) {
        String taskType = row.get("semantic_task_type", String.class);
        return new Manifest(
                required(row.get("artifact_id"), UUID.class),
                required(row.get("project_id"), UUID.class),
                required(row.get("run_id"), UUID.class),
                SemanticArtifactKind.valueOf(text(row.get("artifact_kind"))),
                row.get("metadata_id", UUID.class),
                row.get("semantic_batch_id", UUID.class),
                taskType == null
                        ? null
                        : SemanticTaskType.valueOf(taskType),
                row.get("stage_attempt_id", UUID.class),
                instant(row.get("retention_deadline")),
                LifecycleStatus.valueOf(text(row.get("lifecycle_status"))),
                text(row.get("artifact_locator")),
                row.get("artifact_plaintext_sha256", String.class),
                row.get("artifact_plaintext_bytes", Integer.class),
                row.get("write_token", UUID.class),
                nullableInstant(row.get("write_lease_expires_at")),
                row.get("delete_token", UUID.class),
                instant(row.get("database_observed_at")),
                Boolean.TRUE.equals(row.get("run_deleted", Boolean.class))
        );
    }

    private static int leaseSeconds(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        long seconds;
        try {
            seconds = duration.toSeconds();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "semantic artifact lease is out of range",
                    exception
            );
        }
        if (seconds < MIN_LEASE_SECONDS || seconds > MAX_LEASE_SECONDS) {
            throw new IllegalArgumentException(
                    "semantic artifact lease must be within [5s, 300s]"
            );
        }
        return Math.toIntExact(seconds);
    }

    private static String leaseOwner(String value) {
        if (value == null || value.isBlank() || value.length() > 160) {
            throw new IllegalArgumentException(
                    "semantic orphan leaseOwner is required and bounded"
            );
        }
        return value;
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(
                Objects.requireNonNull(value, "value"),
                java.time.ZoneOffset.UTC
        );
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : instant(value);
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        throw new IllegalStateException(
                "required semantic artifact timestamp is missing"
        );
    }

    private static String text(Object value) {
        return Objects.requireNonNull(value, "required text").toString();
    }

    private static <T> T required(Object value, Class<T> type) {
        return Objects.requireNonNull(type.cast(value), "required value");
    }

    private enum LifecycleStatus {
        RESERVED,
        AVAILABLE,
        EXPIRED,
        DELETE_PENDING,
        ORPHAN_FENCED,
        DELETED
    }

    private record Manifest(
            UUID artifactId,
            UUID projectId,
            UUID runId,
            SemanticArtifactKind kind,
            UUID metadataId,
            UUID semanticBatchId,
            SemanticTaskType taskType,
            UUID stageAttemptId,
            Instant retentionDeadline,
            LifecycleStatus status,
            String locator,
            String artifactDigest,
            Integer artifactBytes,
            UUID writeToken,
            Instant writeLeaseExpiresAt,
            UUID deleteToken,
            Instant databaseObservedAt,
            boolean runDeleted
    ) {
    }

    private record ClaimedManifest(Manifest manifest, WorkPhase phase) {
    }
}
