package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
    .StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
    .QueueSnapshot;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetExportRetentionPort;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetExportRetentionPort.ClaimedArtifact;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Canonical database storage for every persisted Golden dataset value and
 * import payload, including source-derived artifacts of dataset test runs.
 */
@Component
public final class PostgresPushQualityDatasetArtifactStore
    extends PostgresPushDatasetRunArtifactStore
    implements PushDatasetExportRetentionPort {

    private static final int MAX_EXECUTION_CANDIDATE_BYTES = 65_536;
    private static final int MAX_DATASET_IMPORT_BYTES = 10_485_760;
    private static final int MAX_DATASET_EXPORT_BYTES = 67_108_864;
    private static final Duration MAX_IMPORT_RETENTION = Duration.ofHours(24);
    private static final Duration MAX_EXPORT_RETENTION = Duration.ofHours(24);
    private static final Duration DATASET_EXPORT_RETENTION_LEASE =
        Duration.ofMinutes(2);
    private static final Duration MIN_RETENTION_RETRY_DELAY =
        Duration.ofMinutes(1);
    private static final Duration MAX_RETENTION_RETRY_DELAY =
        Duration.ofHours(1);
    private static final int MAX_RETENTION_ATTEMPTS = 10;
    private static final int MAX_RETENTION_BATCH = 500;
    private static final Set<String> DATASET_PARTITIONS = Set.of(
        "imports", "source", "execution-candidates"
    );

    private record StoredPayload(
        byte[] payload,
        String sha256,
        String referenceSha256,
        long size
    ) {
        private StoredPayload {
            payload = payload.clone();
        }
    }

    private record StoredImportPayload(
        byte[] payload,
        String sha256,
        long size
    ) {
        private StoredImportPayload {
            payload = payload.clone();
        }
    }

    private final DatabaseClient database;

    public PostgresPushQualityDatasetArtifactStore(
        DatabaseClient database
    ) {
        super(database);
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<StoredArtifact> storeGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        byte[] plaintext
    ) {
        Objects.requireNonNull(plaintext, "plaintext");
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "imports", importId
        );
        return store(
            projectId, "GOLDEN_DATASET_IMPORT", goldenDatasetId, importId,
            locator, plaintext
        );
    }

    @Override
    public Mono<byte[]> readGoldenDatasetImport(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "imports", importId
            ),
            locator,
            "Golden dataset import locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_DATASET_IMPORT", goldenDatasetId, importId
        ));
    }

    @Override
    public Mono<StoredArtifact> storeDatasetImportStagingSource(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        byte[] content,
        Instant expiresAt
    ) {
        return storeImportPayload(
            "push_quality_dataset_import_staging_sources",
            datasetImportStagingLocator(projectId, datasetId, importJobId),
            projectId,
            datasetId,
            importJobId,
            content,
            expiresAt
        );
    }

    @Override
    public Mono<byte[]> readDatasetImportStagingSource(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        return readImportPayload(
            "push_quality_dataset_import_staging_sources",
            projectId,
            datasetId,
            importJobId
        );
    }

    @Override
    public Mono<StoredArtifact> storeDatasetImportFailureReport(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        byte[] content,
        Instant expiresAt
    ) {
        return storeImportPayload(
            "push_quality_dataset_import_failure_reports",
            datasetImportReportLocator(projectId, datasetId, importJobId),
            projectId,
            datasetId,
            importJobId,
            content,
            expiresAt
        );
    }

    @Override
    public Mono<byte[]> readDatasetImportFailureReport(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        return readImportPayload(
            "push_quality_dataset_import_failure_reports",
            projectId,
            datasetId,
            importJobId
        );
    }

    @Override
    public Mono<StoredArtifact> storeDatasetExportArtifact(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        byte[] content,
        Instant expiresAt
    ) {
        requireCoordinates(
            projectId,
            "DATASET_EXPORT_ARTIFACT",
            datasetId,
            exportJobId
        );
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (content.length < 1 || content.length > MAX_DATASET_EXPORT_BYTES) {
            return Mono.error(new IllegalArgumentException(
                "Dataset export artifact size is invalid"
            ));
        }
        Instant createdAt = Instant.now();
        if (!expiresAt.isAfter(createdAt)
            || expiresAt.isAfter(createdAt.plus(MAX_EXPORT_RETENTION))) {
            return Mono.error(new IllegalArgumentException(
                "Dataset export artifact retention is invalid"
            ));
        }
        byte[] snapshot = content.clone();
        String contentSha256 = sha256(snapshot);
        return database.sql("""
                INSERT INTO push_quality_dataset_export_artifacts (
                    id, export_job_id, project_id, dataset_id, export_format,
                    payload, content_sha256, content_length, created_at,
                    expires_at, retention_next_attempt_at
                )
                SELECT
                    :id, :exportJobId, :projectId, :datasetId,
                    export_format, :payload, :contentSha256, :contentLength,
                    :createdAt, :expiresAt, :expiresAt
                  FROM push_quality_dataset_export_jobs
                 WHERE id = :exportJobId
                   AND project_id = :projectId
                   AND dataset_id = :datasetId
                ON CONFLICT (export_job_id) DO NOTHING
                """)
            .bind("id", UUID.randomUUID())
            .bind("exportJobId", exportJobId)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("payload", snapshot)
            .bind("contentSha256", contentSha256)
            .bind("contentLength", (long) snapshot.length)
            .bind("createdAt", createdAt)
            .bind("expiresAt", expiresAt)
            .fetch()
            .rowsUpdated()
            .then(readDatasetExportPayloadRecord(
                projectId,
                datasetId,
                exportJobId
            ))
            .map(stored -> {
                if (stored.size() != snapshot.length
                    || !contentSha256.equals(stored.sha256())
                    || !Arrays.equals(snapshot, stored.payload())) {
                    throw new IllegalStateException(
                        "Dataset export artifact is immutable"
                    );
                }
                return new StoredArtifact(
                    datasetExportLocator(projectId, datasetId, exportJobId),
                    contentSha256,
                    snapshot.length
                );
            });
    }

    @Override
    public Mono<byte[]> readDatasetExportArtifact(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        requireCoordinates(
            projectId,
            "DATASET_EXPORT_ARTIFACT",
            datasetId,
            exportJobId
        );
        return readDatasetExportPayloadRecord(
            projectId,
            datasetId,
            exportJobId
        )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Dataset export artifact is missing from PostgreSQL"
            )))
            .map(stored -> stored.payload().clone());
    }

    @Override
    public Mono<ClaimedArtifact> claimNext(
        String leaseOwner,
        Instant observedAt,
        Duration leaseDuration
    ) {
        String owner = retentionLeaseOwner(leaseOwner);
        Objects.requireNonNull(observedAt, "observedAt");
        long leaseMillis = retentionLeaseMillis(leaseDuration);
        UUID token = UUID.randomUUID();
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                ),
                candidate AS MATERIALIZED (
                    SELECT artifact.id
                      FROM push_quality_dataset_export_artifacts artifact
                      JOIN push_quality_dataset_export_jobs job
                        ON job.id = artifact.export_job_id
                       AND job.project_id = artifact.project_id
                       AND job.dataset_id = artifact.dataset_id
                      CROSS JOIN db_time
                     WHERE artifact.expires_at <= db_time.occurred_at
                       AND artifact.retention_attempt_count < :maxAttempts
                       AND job.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                       AND (
                           artifact.retention_status = 'ACTIVE'
                           AND artifact.retention_next_attempt_at
                               <= db_time.occurred_at
                           OR artifact.retention_status = 'RUNNING'
                           AND artifact.retention_lease_expires_at
                               <= db_time.occurred_at
                       )
                     ORDER BY artifact.retention_next_attempt_at,
                              artifact.expires_at,
                              artifact.export_job_id
                     FOR UPDATE OF artifact, job SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET retention_status = 'RUNNING',
                       retention_lease_owner = :leaseOwner,
                       retention_lease_token = :leaseToken,
                       retention_lease_expires_at = db_time.occurred_at
                           + (:leaseMillis * interval '1 millisecond'),
                       retention_attempt_count =
                           artifact.retention_attempt_count + 1
                  FROM candidate, db_time
                 WHERE artifact.id = candidate.id
                RETURNING artifact.id AS artifact_id,
                          artifact.project_id,
                          artifact.dataset_id,
                          artifact.export_job_id,
                          artifact.retention_lease_owner,
                          artifact.retention_lease_token,
                          artifact.retention_attempt_count
                """)
            .bind("leaseOwner", owner)
            .bind("leaseToken", token)
            .bind("leaseMillis", leaseMillis)
            .bind("maxAttempts", MAX_RETENTION_ATTEMPTS)
            .map((row, ignored) -> new ClaimedArtifact(
                Objects.requireNonNull(row.get("artifact_id", UUID.class)),
                Objects.requireNonNull(row.get("project_id", UUID.class)),
                Objects.requireNonNull(row.get("dataset_id", UUID.class)),
                Objects.requireNonNull(
                    row.get("export_job_id", UUID.class)
                ),
                Objects.requireNonNull(
                    row.get("retention_lease_owner", String.class)
                ),
                Objects.requireNonNull(
                    row.get("retention_lease_token", UUID.class)
                ),
                Objects.requireNonNull(
                    row.get("retention_attempt_count", Integer.class)
                )
            ))
            .one();
    }

    @Override
    public Mono<Boolean> renewLease(
        ClaimedArtifact claimed,
        Instant observedAt,
        Duration leaseDuration
    ) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(observedAt, "observedAt");
        long leaseMillis = retentionLeaseMillis(leaseDuration);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET retention_lease_expires_at = GREATEST(
                           artifact.retention_lease_expires_at,
                           db_time.occurred_at
                               + (:leaseMillis * interval '1 millisecond')
                       )
                  FROM db_time
                 WHERE artifact.id = :artifactId
                   AND artifact.project_id = :projectId
                   AND artifact.dataset_id = :datasetId
                   AND artifact.export_job_id = :exportJobId
                   AND artifact.retention_status = 'RUNNING'
                   AND artifact.retention_lease_owner = :leaseOwner
                   AND artifact.retention_lease_token = :leaseToken
                   AND artifact.retention_lease_expires_at
                       > db_time.occurred_at
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_dataset_export_jobs job
                        WHERE job.id = artifact.export_job_id
                          AND job.project_id = artifact.project_id
                          AND job.dataset_id = artifact.dataset_id
                          AND job.status IN (
                              'COMPLETED',
                              'FAILED',
                              'CANCELLED'
                          )
                   )
                """)
            .bind("leaseMillis", leaseMillis)
            .bind("artifactId", claimed.artifactId())
            .bind("projectId", claimed.projectId())
            .bind("datasetId", claimed.datasetId())
            .bind("exportJobId", claimed.exportJobId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> purge(ClaimedArtifact claimed, Instant observedAt) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(observedAt, "observedAt");
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET payload = NULL,
                       retention_status = 'PURGED',
                       retention_next_attempt_at = db_time.occurred_at,
                       retention_lease_owner = NULL,
                       retention_lease_token = NULL,
                       retention_lease_expires_at = NULL,
                       purged_at = db_time.occurred_at
                  FROM db_time
                 WHERE artifact.id = :artifactId
                   AND artifact.project_id = :projectId
                   AND artifact.dataset_id = :datasetId
                   AND artifact.export_job_id = :exportJobId
                   AND artifact.expires_at <= db_time.occurred_at
                   AND artifact.retention_status = 'RUNNING'
                   AND artifact.retention_lease_owner = :leaseOwner
                   AND artifact.retention_lease_token = :leaseToken
                   AND artifact.retention_lease_expires_at
                       > db_time.occurred_at
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_dataset_export_jobs job
                        WHERE job.id = artifact.export_job_id
                          AND job.project_id = artifact.project_id
                          AND job.dataset_id = artifact.dataset_id
                          AND job.status IN (
                              'COMPLETED',
                              'FAILED',
                              'CANCELLED'
                          )
                   )
                """)
            .bind("artifactId", claimed.artifactId())
            .bind("projectId", claimed.projectId())
            .bind("datasetId", claimed.datasetId())
            .bind("exportJobId", claimed.exportJobId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> retry(
        ClaimedArtifact claimed,
        Duration retryDelay,
        Instant observedAt
    ) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(observedAt, "observedAt");
        long retryMillis = retentionRetryMillis(retryDelay);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET retention_status = 'ACTIVE',
                       retention_next_attempt_at = db_time.occurred_at
                           + (:retryMillis * interval '1 millisecond'),
                       retention_lease_owner = NULL,
                       retention_lease_token = NULL,
                       retention_lease_expires_at = NULL
                  FROM db_time
                 WHERE artifact.id = :artifactId
                   AND artifact.project_id = :projectId
                   AND artifact.dataset_id = :datasetId
                   AND artifact.export_job_id = :exportJobId
                   AND artifact.expires_at <= db_time.occurred_at
                   AND artifact.retention_status = 'RUNNING'
                   AND artifact.retention_attempt_count < :maxAttempts
                   AND artifact.retention_lease_owner = :leaseOwner
                   AND artifact.retention_lease_token = :leaseToken
                   AND artifact.retention_lease_expires_at
                       > db_time.occurred_at
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_dataset_export_jobs job
                        WHERE job.id = artifact.export_job_id
                          AND job.project_id = artifact.project_id
                          AND job.dataset_id = artifact.dataset_id
                          AND job.status IN (
                              'COMPLETED',
                              'FAILED',
                              'CANCELLED'
                          )
                   )
                """)
            .bind("retryMillis", retryMillis)
            .bind("maxAttempts", MAX_RETENTION_ATTEMPTS)
            .bind("artifactId", claimed.artifactId())
            .bind("projectId", claimed.projectId())
            .bind("datasetId", claimed.datasetId())
            .bind("exportJobId", claimed.exportJobId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> fail(ClaimedArtifact claimed, Instant observedAt) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(observedAt, "observedAt");
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET retention_status = 'FAILED',
                       retention_next_attempt_at = db_time.occurred_at,
                       retention_lease_owner = NULL,
                       retention_lease_token = NULL,
                       retention_lease_expires_at = NULL
                  FROM db_time
                 WHERE artifact.id = :artifactId
                   AND artifact.project_id = :projectId
                   AND artifact.dataset_id = :datasetId
                   AND artifact.export_job_id = :exportJobId
                   AND artifact.expires_at <= db_time.occurred_at
                   AND artifact.retention_status = 'RUNNING'
                   AND artifact.retention_lease_owner = :leaseOwner
                   AND artifact.retention_lease_token = :leaseToken
                   AND artifact.retention_lease_expires_at
                       > db_time.occurred_at
                   AND EXISTS (
                       SELECT 1
                         FROM push_quality_dataset_export_jobs job
                        WHERE job.id = artifact.export_job_id
                          AND job.project_id = artifact.project_id
                          AND job.dataset_id = artifact.dataset_id
                          AND job.status IN (
                              'COMPLETED',
                              'FAILED',
                              'CANCELLED'
                          )
                   )
                """)
            .bind("artifactId", claimed.artifactId())
            .bind("projectId", claimed.projectId())
            .bind("datasetId", claimed.datasetId())
            .bind("exportJobId", claimed.exportJobId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Integer> reconcileExpiredExhausted(int limit) {
        int boundedLimit = retentionBatchLimit(limit);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                ),
                candidate AS MATERIALIZED (
                    SELECT artifact.id
                      FROM push_quality_dataset_export_artifacts artifact
                      JOIN push_quality_dataset_export_jobs job
                        ON job.id = artifact.export_job_id
                       AND job.project_id = artifact.project_id
                       AND job.dataset_id = artifact.dataset_id
                      CROSS JOIN db_time
                     WHERE artifact.expires_at <= db_time.occurred_at
                       AND artifact.retention_status = 'RUNNING'
                       AND artifact.retention_attempt_count >= :maxAttempts
                       AND artifact.retention_lease_expires_at
                           <= db_time.occurred_at
                       AND job.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                     ORDER BY artifact.retention_lease_expires_at,
                              artifact.export_job_id
                     FOR UPDATE OF artifact, job SKIP LOCKED
                     LIMIT :limit
                )
                UPDATE push_quality_dataset_export_artifacts artifact
                   SET retention_status = 'FAILED',
                       retention_lease_owner = NULL,
                       retention_lease_token = NULL,
                       retention_lease_expires_at = NULL
                  FROM candidate
                 WHERE artifact.id = candidate.id
                """)
            .bind("maxAttempts", MAX_RETENTION_ATTEMPTS)
            .bind("limit", boundedLimit)
            .fetch()
            .rowsUpdated()
            .map(Math::toIntExact);
    }

    @Override
    public Mono<QueueSnapshot> queueSnapshot() {
        return database.sql("""
                WITH observed AS MATERIALIZED (
                    SELECT clock_timestamp() AS now
                ),
                eligible AS (
                    SELECT CASE
                               WHEN artifact.retention_status = 'RUNNING'
                                   THEN artifact.retention_lease_expires_at
                               ELSE GREATEST(
                                   artifact.expires_at,
                                   artifact.retention_next_attempt_at
                               )
                           END AS ready_at
                      FROM push_quality_dataset_export_artifacts artifact
                      JOIN push_quality_dataset_export_jobs job
                        ON job.id = artifact.export_job_id
                       AND job.project_id = artifact.project_id
                       AND job.dataset_id = artifact.dataset_id
                      CROSS JOIN observed
                     WHERE artifact.expires_at <= observed.now
                       AND artifact.retention_attempt_count
                           < :maxAttempts
                       AND job.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                       AND (
                           artifact.retention_status = 'ACTIVE'
                           AND artifact.retention_next_attempt_at
                               <= observed.now
                           OR artifact.retention_status = 'RUNNING'
                           AND artifact.retention_lease_expires_at
                               <= observed.now
                       )
                )
                SELECT COUNT(eligible.ready_at) AS queue_depth,
                       COALESCE(
                           GREATEST(
                               0,
                               EXTRACT(EPOCH FROM (
                                   observed.now - MIN(eligible.ready_at)
                               ))
                           ),
                           0
                       ) AS oldest_ready_age_seconds,
                       observed.now AS observed_at
                  FROM observed
                  LEFT JOIN eligible ON TRUE
                 GROUP BY observed.now
                """)
            .bind("maxAttempts", MAX_RETENTION_ATTEMPTS)
            .map((row, ignored) -> new QueueSnapshot(
                Objects.requireNonNull(
                    row.get("queue_depth", Number.class)
                ).longValue(),
                Duration.ofSeconds(Objects.requireNonNull(
                    row.get("oldest_ready_age_seconds", Number.class)
                ).longValue()),
                Objects.requireNonNull(
                    row.get("observed_at", OffsetDateTime.class)
                ).toInstant()
            ))
            .one();
    }

    @Override
    public Mono<StoredArtifact> storeGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        NormalizedContent content
    ) {
        Objects.requireNonNull(content, "content");
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "source", sourceItemId
        );
        return encode(content).flatMap(payload -> store(
            projectId, "GOLDEN_DATASET_SOURCE", goldenDatasetId,
            sourceItemId, locator, payload,
            PushContentFingerprints.normalizedContentHash(content)
        ));
    }

    @Override
    public Mono<NormalizedContent> readGoldenDatasetSource(
        UUID projectId,
        UUID goldenDatasetId,
        UUID sourceItemId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "source", sourceItemId
            ),
            locator,
            "Golden dataset source locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_DATASET_SOURCE", goldenDatasetId, sourceItemId
        )).flatMap(this::decode);
    }

    @Override
    public Mono<StoredArtifact> storeGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        byte[] envelope
    ) {
        Objects.requireNonNull(envelope, "envelope");
        if (envelope.length < 1
            || envelope.length > MAX_EXECUTION_CANDIDATE_BYTES) {
            return Mono.error(new IllegalArgumentException(
                "Golden candidate envelope size is invalid"
            ));
        }
        String locator = goldenDatasetLocator(
            projectId, goldenDatasetId, "execution-candidates", candidateId
        );
        return store(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId, locator, envelope
        );
    }

    @Override
    public Mono<byte[]> readGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "execution-candidates",
                candidateId
            ),
            locator,
            "Golden candidate locator does not match its owner"
        ).then(read(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId
        ));
    }

    @Override
    public Mono<Void> deleteUnreferencedGoldenExecutionCandidate(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        String locator
    ) {
        return requireLocator(
            goldenDatasetLocator(
                projectId, goldenDatasetId, "execution-candidates",
                candidateId
            ),
            locator,
            "Golden candidate locator does not match its owner"
        ).then(delete(
            projectId, "GOLDEN_EXECUTION_CANDIDATE", goldenDatasetId,
            candidateId
        ));
    }

    private Mono<StoredArtifact> store(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId,
        String locator,
        byte[] plaintext
    ) {
        return store(
            projectId, artifactKind, scopeId, artifactId, locator, plaintext,
            sha256(plaintext)
        );
    }

    private Mono<StoredArtifact> storeImportPayload(
        String table,
        String locator,
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        byte[] content,
        Instant expiresAt
    ) {
        requireCoordinates(projectId, table, datasetId, importJobId);
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (content.length < 1 || content.length > MAX_DATASET_IMPORT_BYTES) {
            return Mono.error(new IllegalArgumentException(
                "Dataset import artifact size is invalid"
            ));
        }
        Instant createdAt = Instant.now();
        if (!expiresAt.isAfter(createdAt)
            || expiresAt.isAfter(createdAt.plus(MAX_IMPORT_RETENTION))) {
            return Mono.error(new IllegalArgumentException(
                "Dataset import artifact retention is invalid"
            ));
        }
        byte[] snapshot = content.clone();
        String contentSha256 = sha256(snapshot);
        String insert = "push_quality_dataset_import_staging_sources".equals(table)
            ? """
                INSERT INTO push_quality_dataset_import_staging_sources (
                    id, import_job_id, project_id, dataset_id, payload,
                    content_sha256, content_length, created_at, expires_at
                ) VALUES (
                    :id, :importJobId, :projectId, :datasetId, :payload,
                    :contentSha256, :contentLength, :createdAt, :expiresAt
                )
                ON CONFLICT (import_job_id) DO NOTHING
                """
            : """
                INSERT INTO push_quality_dataset_import_failure_reports (
                    id, import_job_id, project_id, dataset_id, payload,
                    content_sha256, content_length, created_at, expires_at
                ) VALUES (
                    :id, :importJobId, :projectId, :datasetId, :payload,
                    :contentSha256, :contentLength, :createdAt, :expiresAt
                )
                ON CONFLICT (import_job_id) DO NOTHING
                """;
        return database.sql(insert)
            .bind("id", UUID.randomUUID())
            .bind("importJobId", importJobId)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("payload", snapshot)
            .bind("contentSha256", contentSha256)
            .bind("contentLength", (long) snapshot.length)
            .bind("createdAt", createdAt)
            .bind("expiresAt", expiresAt)
            .fetch().rowsUpdated()
            .then(readImportPayloadRecord(
                table, projectId, datasetId, importJobId
            ))
            .map(stored -> {
                if (stored.size() != snapshot.length
                    || !contentSha256.equals(stored.sha256())
                    || !Arrays.equals(snapshot, stored.payload())) {
                    throw new IllegalStateException(
                        "Dataset import artifact is immutable"
                    );
                }
                return new StoredArtifact(locator, contentSha256, snapshot.length);
            });
    }

    private Mono<byte[]> readImportPayload(
        String table,
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, table, datasetId, importJobId);
        return readImportPayloadRecord(table, projectId, datasetId, importJobId)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Dataset import artifact is missing from PostgreSQL"
            )))
            .map(stored -> stored.payload().clone());
    }

    private Mono<StoredImportPayload> readImportPayloadRecord(
        String table,
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        String select = "push_quality_dataset_import_staging_sources".equals(table)
            ? """
                SELECT payload, content_sha256, content_length
                  FROM push_quality_dataset_import_staging_sources
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                """
            : """
                SELECT payload, content_sha256, content_length
                  FROM push_quality_dataset_import_failure_reports
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                """;
        return database.sql(select)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .map((row, ignored) -> new StoredImportPayload(
                Objects.requireNonNull(row.get("payload", byte[].class)),
                Objects.requireNonNull(row.get("content_sha256", String.class)),
                Objects.requireNonNull(row.get("content_length", Long.class))
            ))
            .one()
            .map(stored -> {
                if (stored.size() != stored.payload().length
                    || !stored.sha256().equals(sha256(stored.payload()))) {
                    throw new IllegalStateException(
                        "DATASET_IMPORT_ARTIFACT_INTEGRITY_MISMATCH"
                    );
                }
                return stored;
            });
    }

    private Mono<StoredImportPayload> readDatasetExportPayloadRecord(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        return database.sql("""
                SELECT payload, content_sha256, content_length
                  FROM push_quality_dataset_export_artifacts
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND export_job_id = :exportJobId
                   AND retention_status = 'ACTIVE'
                   AND expires_at > clock_timestamp()
                   AND payload IS NOT NULL
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("exportJobId", exportJobId)
            .map((row, ignored) -> new StoredImportPayload(
                Objects.requireNonNull(row.get("payload", byte[].class)),
                Objects.requireNonNull(
                    row.get("content_sha256", String.class)
                ),
                Objects.requireNonNull(
                    row.get("content_length", Long.class)
                )
            ))
            .one()
            .map(stored -> {
                if (stored.size() != stored.payload().length
                    || !stored.sha256().equals(sha256(stored.payload()))) {
                    throw new IllegalStateException(
                        "DATASET_EXPORT_ARTIFACT_INTEGRITY_MISMATCH"
                    );
                }
                return stored;
            });
    }

    private Mono<StoredArtifact> store(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId,
        String locator,
        byte[] plaintext,
        String referenceSha256
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        Objects.requireNonNull(plaintext, "plaintext");
        if (plaintext.length == 0) {
            return Mono.error(new IllegalArgumentException(
                "Golden dataset artifact cannot be empty"
            ));
        }
        byte[] snapshot = plaintext.clone();
        String sha256 = sha256(snapshot);
        if (referenceSha256 == null
            || !referenceSha256.matches("[0-9a-f]{64}")) {
            return Mono.error(new IllegalArgumentException(
                "Golden dataset reference hash is invalid"
            ));
        }
        return database.sql("""
                INSERT INTO push_quality_dataset_artifacts (
                    project_id, artifact_kind, scope_id, artifact_id,
                    payload, content_sha256, reference_sha256,
                    content_length, created_at
                ) VALUES (
                    :projectId, :artifactKind, :scopeId, :artifactId,
                    :payload, :contentSha256, :referenceSha256,
                    :contentLength,
                    clock_timestamp()
                )
                ON CONFLICT (project_id, artifact_kind, scope_id, artifact_id)
                DO NOTHING
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .bind("payload", snapshot)
            .bind("contentSha256", sha256)
            .bind("referenceSha256", referenceSha256)
            .bind("contentLength", (long) snapshot.length)
            .fetch().rowsUpdated()
            .then(readStored(projectId, artifactKind, scopeId, artifactId))
            .map(stored -> {
                if (!sha256.equals(stored.sha256())
                    || !referenceSha256.equals(stored.referenceSha256())
                    || stored.size() != snapshot.length
                    || !Arrays.equals(snapshot, stored.payload())) {
                    throw new IllegalStateException(
                        "Golden dataset artifact is immutable"
                    );
                }
                return new StoredArtifact(locator, sha256, snapshot.length);
            });
    }

    private Mono<byte[]> read(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        return readStored(projectId, artifactKind, scopeId, artifactId)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Golden dataset artifact is missing from PostgreSQL"
            )))
            .map(stored -> stored.payload().clone());
    }

    private Mono<StoredPayload> readStored(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        return database.sql("""
                SELECT payload, content_sha256, reference_sha256,
                       content_length
                  FROM push_quality_dataset_artifacts
                 WHERE project_id = :projectId
                   AND artifact_kind = :artifactKind
                   AND scope_id = :scopeId
                   AND artifact_id = :artifactId
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .map((row, ignored) -> new StoredPayload(
                Objects.requireNonNull(row.get("payload", byte[].class)),
                Objects.requireNonNull(
                    row.get("content_sha256", String.class)
                ),
                Objects.requireNonNull(
                    row.get("reference_sha256", String.class)
                ),
                Objects.requireNonNull(
                    row.get("content_length", Long.class)
                )
            ))
            .one().map(stored -> {
                if (stored.size() != stored.payload().length || !stored.sha256().equals(sha256(stored.payload()))) {
                    throw new IllegalStateException("GOLDEN_DATASET_ARTIFACT_INTEGRITY_MISMATCH");
                }
                return stored;
            });
    }

    private Mono<Void> delete(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        requireCoordinates(projectId, artifactKind, scopeId, artifactId);
        return database.sql("""
                DELETE FROM push_quality_dataset_artifacts
                 WHERE project_id = :projectId
                   AND artifact_kind = :artifactKind
                   AND scope_id = :scopeId
                   AND artifact_id = :artifactId
                """)
            .bind("projectId", projectId)
            .bind("artifactKind", artifactKind)
            .bind("scopeId", scopeId)
            .bind("artifactId", artifactId)
            .fetch().rowsUpdated()
            .then();
    }

    private Mono<byte[]> encode(NormalizedContent content) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.encode(content));
    }

    private Mono<NormalizedContent> decode(byte[] payload) {
        return Mono.fromCallable(() -> PushNormalizedContentCodec.decode(
            new ByteArrayInputStream(payload)
        ));
    }

    private static Mono<Void> requireLocator(
        String expected,
        String actual,
        String message
    ) {
        return expected.equals(actual)
            ? Mono.empty()
            : Mono.error(new IllegalArgumentException(message));
    }

    private static void requireCoordinates(
        UUID projectId,
        String artifactKind,
        UUID scopeId,
        UUID artifactId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(artifactKind, "artifactKind");
        Objects.requireNonNull(scopeId, "scopeId");
        Objects.requireNonNull(artifactId, "artifactId");
    }

    private static String goldenDatasetLocator(
        UUID projectId,
        UUID goldenDatasetId,
        String partition,
        UUID artifactId
    ) {
        if (!DATASET_PARTITIONS.contains(partition)) {
            throw new IllegalArgumentException(
                "Golden dataset artifact partition is invalid"
            );
        }
        requireCoordinates(
            projectId, "GOLDEN_DATASET_" + partition, goldenDatasetId,
            artifactId
        );
        return "pushquality://projects/" + projectId
            + "/golden-datasets/" + goldenDatasetId + "/" + partition
            + "/" + artifactId;
    }

    private static String datasetImportStagingLocator(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(
            projectId, "DATASET_IMPORT_STAGING", datasetId, importJobId
        );
        return "pushquality://projects/" + projectId + "/datasets/" + datasetId
            + "/imports/" + importJobId + "/staging-source";
    }

    private static String datasetImportReportLocator(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(
            projectId, "DATASET_IMPORT_REPORT", datasetId, importJobId
        );
        return "pushquality://projects/" + projectId + "/datasets/" + datasetId
            + "/imports/" + importJobId + "/validation-report";
    }

    private static String datasetExportLocator(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        requireCoordinates(
            projectId,
            "DATASET_EXPORT_ARTIFACT",
            datasetId,
            exportJobId
        );
        return "pushquality://projects/" + projectId + "/datasets/" + datasetId
            + "/exports/" + exportJobId + "/artifact";
    }

    private static String retentionLeaseOwner(String value) {
        String normalized = Objects.requireNonNull(value, "leaseOwner").trim();
        if (normalized.isEmpty() || normalized.length() > 255) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_RETENTION_OWNER_INVALID"
            );
        }
        return normalized;
    }

    private static long retentionLeaseMillis(Duration value) {
        if (!DATASET_EXPORT_RETENTION_LEASE.equals(value)) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_RETENTION_LEASE_INVALID"
            );
        }
        return value.toMillis();
    }

    private static long retentionRetryMillis(Duration value) {
        Objects.requireNonNull(value, "retryDelay");
        if (value.compareTo(MIN_RETENTION_RETRY_DELAY) < 0
            || value.compareTo(MAX_RETENTION_RETRY_DELAY) > 0) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_RETENTION_RETRY_INVALID"
            );
        }
        return value.toMillis();
    }

    private static int retentionBatchLimit(int value) {
        if (value < 1 || value > MAX_RETENTION_BATCH) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_RETENTION_BATCH_INVALID"
            );
        }
        return value;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "SHA-256 is unavailable", exception
            );
        }
    }
}
