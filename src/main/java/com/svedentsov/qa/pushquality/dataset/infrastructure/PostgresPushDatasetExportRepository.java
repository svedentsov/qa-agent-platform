package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ClaimedExport;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.CreateOrReplay;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportCompletion;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportFormat;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportStatus;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.NewExportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.OracleProfile;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.WorkerAuthorization;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL persistence for the canonical dataset export resource.
 *
 * <p>It stores no export payload itself: content remains owned exclusively by
 * {@code PushArtifactStorePort} in the dedicated export-artifact relation.</p>
 */
@Repository
public class PostgresPushDatasetExportRepository
    implements PushDatasetExportPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushDatasetExportRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<CreateOrReplay> createOrReplay(NewExportJob job) {
        Objects.requireNonNull(job, "job");
        WorkerAuthorization authorization = job.workerAuthorization();
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_export_jobs (
                    id, project_id, dataset_id, resolved_revision,
                    export_format, oracle_profile, query_fingerprint,
                    query_spec, export_contract_version, request_fingerprint,
                    idempotency_key_hash, authorization_actor_user_id,
                    authorization_stamp, authorization_captured_at,
                    oracle_authorization_stamp,
                    oracle_authorization_captured_at, status, worker_eligible,
                    next_attempt_at, retention_expires_at, created_by,
                    created_at, updated_at
                ) VALUES (
                    :exportJobId, :projectId, :datasetId, :resolvedRevision,
                    :exportFormat, :oracleProfile, :queryFingerprint,
                    :querySpec, :exportContractVersion, :requestFingerprint,
                    :idempotencyKeyHash, :authorizationActorUserId,
                    :authorizationStamp, :authorizationCapturedAt,
                    :oracleAuthorizationStamp,
                    :oracleAuthorizationCapturedAt, :status, :workerEligible,
                    :nextAttemptAt, :retentionExpiresAt, :actor,
                    :createdAt, :createdAt
                )
                ON CONFLICT DO NOTHING
                """)
            .bind("exportJobId", job.exportJobId())
            .bind("projectId", job.projectId())
            .bind("datasetId", job.datasetId())
            .bind("resolvedRevision", job.resolvedRevision())
            .bind("exportFormat", job.format().name())
            .bind("oracleProfile", job.oracleProfile().name())
            .bind("queryFingerprint", job.queryFingerprint())
            .bind("querySpec", json(job.querySpec()))
            .bind("exportContractVersion", EXPORT_CONTRACT_VERSION)
            .bind("requestFingerprint", job.requestFingerprint())
            .bind("idempotencyKeyHash", job.idempotencyKeyHash())
            .bind("status", job.initialStatus().name())
            .bind(
                "workerEligible",
                job.initialStatus() == ExportStatus.PENDING
            )
            .bind("nextAttemptAt", job.createdAt())
            .bind("retentionExpiresAt", job.retentionExpiresAt())
            .bind("actor", job.actor())
            .bind("createdAt", job.createdAt());
        insert = bindAuthorization(insert, authorization);
        return insert.fetch()
            .rowsUpdated()
            .flatMap(inserted -> inserted == 1
                ? findJob(
                    job.projectId(),
                    job.datasetId(),
                    job.exportJobId()
                ).map(stored -> new CreateOrReplay(stored, true, true))
                : findIdempotencyReplay(job)
            );
    }

    @Override
    public Mono<ExportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        requireCoordinates(projectId, datasetId, exportJobId);
        return database.sql("""
                SELECT id AS export_job_id, project_id, dataset_id,
                       resolved_revision, export_format, oracle_profile,
                       query_fingerprint, query_spec::text AS query_spec_json,
                       export_contract_version, status, exported_row_count,
                       artifact_sha256, artifact_size_bytes, manifest_sha256,
                       failure_code, created_at, completed_at,
                       retention_expires_at, authorization_actor_user_id,
                       authorization_stamp, authorization_captured_at,
                       oracle_authorization_stamp,
                       oracle_authorization_captured_at
                  FROM push_quality_dataset_export_jobs
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND id = :exportJobId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("exportJobId", exportJobId)
            .map((row, ignored) -> job(row))
            .one();
    }

    @Override
    public Mono<ExportJob> complete(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        ExportCompletion completion
    ) {
        requireCoordinates(projectId, datasetId, exportJobId);
        Objects.requireNonNull(completion, "completion");
        return database.sql("""
                UPDATE push_quality_dataset_export_jobs
                   SET status = 'COMPLETED',
                       exported_row_count = :exportedRowCount,
                       artifact_sha256 = :artifactSha256,
                       artifact_size_bytes = :artifactSizeBytes,
                       manifest_sha256 = :manifestSha256,
                       failure_code = NULL,
                       completed_at = :completedAt,
                       updated_at = :completedAt
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND id = :exportJobId
                   AND status = 'RUNNING'
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("exportJobId", exportJobId)
            .bind("exportedRowCount", completion.exportedRowCount())
            .bind("artifactSha256", completion.artifactSha256())
            .bind("artifactSizeBytes", completion.artifactSizeBytes())
            .bind("manifestSha256", completion.manifestSha256())
            .bind("completedAt", completion.completedAt())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? findJob(projectId, datasetId, exportJobId)
                : findJob(projectId, datasetId, exportJobId)
                    .flatMap(stored -> stored.status() == ExportStatus.COMPLETED
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException(
                            "PUSH_DATASET_EXPORT_COMPLETION_CONFLICT"
                        )))
            );
    }

    @Override
    public Mono<ExportJob> fail(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        String failureCode,
        Instant completedAt
    ) {
        requireCoordinates(projectId, datasetId, exportJobId);
        if (failureCode == null || !failureCode.matches(
            "[A-Z][A-Z0-9_]{2,119}"
        )) {
            return Mono.error(new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_FAILURE_CODE_INVALID"
            ));
        }
        Objects.requireNonNull(completedAt, "completedAt");
        return database.sql("""
                UPDATE push_quality_dataset_export_jobs
                   SET status = 'FAILED',
                       failure_code = :failureCode,
                       completed_at = :completedAt,
                       updated_at = :completedAt
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND id = :exportJobId
                   AND status IN ('PENDING', 'RUNNING')
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("exportJobId", exportJobId)
            .bind("failureCode", failureCode)
            .bind("completedAt", completedAt)
            .fetch()
            .rowsUpdated()
            .then(findJob(projectId, datasetId, exportJobId));
    }

    @Override
    public Mono<ClaimedExport> claimNext(
        String leaseOwner,
        Instant observedAt,
        Duration leaseDuration
    ) {
        String owner = leaseOwner(leaseOwner);
        Objects.requireNonNull(observedAt, "observedAt");
        UUID token = UUID.randomUUID();
        long leaseMillis = leaseMillis(leaseDuration);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                ),
                candidate AS MATERIALIZED (
                    SELECT job.id
                      FROM push_quality_dataset_export_jobs job
                      CROSS JOIN db_time
                     WHERE job.worker_eligible
                       AND job.retention_expires_at > db_time.occurred_at
                       AND (
                           job.status = 'PENDING'
                           AND job.next_attempt_at <= db_time.occurred_at
                           OR job.status = 'RUNNING'
                           AND job.lease_expires_at <= db_time.occurred_at
                       )
                     ORDER BY job.next_attempt_at, job.created_at, job.id
                     FOR UPDATE OF job SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_quality_dataset_export_jobs job
                   SET status = 'RUNNING',
                       lease_owner = :leaseOwner,
                       lease_token = :leaseToken,
                       lease_expires_at = db_time.occurred_at
                           + (:leaseMillis * interval '1 millisecond'),
                       attempt_count = job.attempt_count + 1,
                       failure_code = NULL,
                       updated_at = db_time.occurred_at
                  FROM candidate, db_time
                 WHERE job.id = candidate.id
                RETURNING job.id AS export_job_id,
                          job.project_id,
                          job.dataset_id,
                          job.resolved_revision,
                          job.export_format,
                          job.oracle_profile,
                          job.query_fingerprint,
                          job.query_spec::text AS query_spec_json,
                          job.export_contract_version,
                          job.status,
                          job.exported_row_count,
                          job.artifact_sha256,
                          job.artifact_size_bytes,
                          job.manifest_sha256,
                          job.failure_code,
                          job.created_at,
                          job.completed_at,
                          job.retention_expires_at,
                          job.authorization_actor_user_id,
                          job.authorization_stamp,
                          job.authorization_captured_at,
                          job.oracle_authorization_stamp,
                          job.oracle_authorization_captured_at,
                          job.lease_owner,
                          job.lease_token,
                          job.attempt_count
                """)
            .bind("leaseOwner", owner)
            .bind("leaseToken", token)
            .bind("leaseMillis", leaseMillis)
            .map((row, ignored) -> new ClaimedExport(
                job(row),
                required(row, "lease_owner", String.class),
                required(row, "lease_token", UUID.class),
                required(row, "attempt_count", Integer.class)
            ))
            .one();
    }

    @Override
    public Mono<Boolean> renewLease(
        ClaimedExport claimed,
        Instant observedAt,
        Duration leaseDuration
    ) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(observedAt, "observedAt");
        long leaseMillis = leaseMillis(leaseDuration);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_jobs job
                   SET lease_expires_at = GREATEST(
                           job.lease_expires_at,
                           db_time.occurred_at
                               + (:leaseMillis * interval '1 millisecond')
                       ),
                       updated_at = GREATEST(
                           job.updated_at,
                           db_time.occurred_at
                       )
                  FROM db_time
                 WHERE job.id = :exportJobId
                   AND job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.status = 'RUNNING'
                   AND job.worker_eligible
                   AND job.lease_owner = :leaseOwner
                   AND job.lease_token = :leaseToken
                   AND job.lease_expires_at > db_time.occurred_at
                """)
            .bind("leaseMillis", leaseMillis)
            .bind("exportJobId", claimed.job().exportJobId())
            .bind("projectId", claimed.job().projectId())
            .bind("datasetId", claimed.job().datasetId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> complete(
        ClaimedExport claimed,
        ExportCompletion completion
    ) {
        Objects.requireNonNull(claimed, "claimed");
        Objects.requireNonNull(completion, "completion");
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_jobs job
                   SET status = 'COMPLETED',
                       exported_row_count = :exportedRowCount,
                       artifact_sha256 = :artifactSha256,
                       artifact_size_bytes = :artifactSizeBytes,
                       manifest_sha256 = :manifestSha256,
                       failure_code = NULL,
                       completed_at = db_time.occurred_at,
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = db_time.occurred_at
                  FROM db_time
                 WHERE job.id = :exportJobId
                   AND job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.status = 'RUNNING'
                   AND job.worker_eligible
                   AND job.lease_owner = :leaseOwner
                   AND job.lease_token = :leaseToken
                   AND job.lease_expires_at > db_time.occurred_at
                """)
            .bind("exportedRowCount", completion.exportedRowCount())
            .bind("artifactSha256", completion.artifactSha256())
            .bind("artifactSizeBytes", completion.artifactSizeBytes())
            .bind("manifestSha256", completion.manifestSha256())
            .bind("exportJobId", claimed.job().exportJobId())
            .bind("projectId", claimed.job().projectId())
            .bind("datasetId", claimed.job().datasetId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> retry(
        ClaimedExport claimed,
        String failureCode,
        Duration retryDelay,
        Instant observedAt
    ) {
        Objects.requireNonNull(claimed, "claimed");
        String code = failureCode(failureCode);
        Objects.requireNonNull(observedAt, "observedAt");
        long retryMillis = retryMillis(retryDelay);
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_jobs job
                   SET status = 'PENDING',
                       failure_code = :failureCode,
                       next_attempt_at = db_time.occurred_at
                           + (:retryMillis * interval '1 millisecond'),
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = db_time.occurred_at
                  FROM db_time
                 WHERE job.id = :exportJobId
                   AND job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.status = 'RUNNING'
                   AND job.worker_eligible
                   AND job.lease_owner = :leaseOwner
                   AND job.lease_token = :leaseToken
                   AND job.lease_expires_at > db_time.occurred_at
                """)
            .bind("failureCode", code)
            .bind("retryMillis", retryMillis)
            .bind("exportJobId", claimed.job().exportJobId())
            .bind("projectId", claimed.job().projectId())
            .bind("datasetId", claimed.job().datasetId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> fail(
        ClaimedExport claimed,
        String failureCode,
        Instant observedAt
    ) {
        Objects.requireNonNull(claimed, "claimed");
        String code = failureCode(failureCode);
        Objects.requireNonNull(observedAt, "observedAt");
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_quality_dataset_export_jobs job
                   SET status = 'FAILED',
                       failure_code = :failureCode,
                       completed_at = db_time.occurred_at,
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = db_time.occurred_at
                  FROM db_time
                 WHERE job.id = :exportJobId
                   AND job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.status = 'RUNNING'
                   AND job.worker_eligible
                   AND job.lease_owner = :leaseOwner
                   AND job.lease_token = :leaseToken
                   AND job.lease_expires_at > db_time.occurred_at
                """)
            .bind("failureCode", code)
            .bind("exportJobId", claimed.job().exportJobId())
            .bind("projectId", claimed.job().projectId())
            .bind("datasetId", claimed.job().datasetId())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<QueueSnapshot> queueSnapshot() {
        return database.sql("""
                WITH observed AS MATERIALIZED (
                    SELECT clock_timestamp() AS now
                ), eligible AS (
                    SELECT CASE
                               WHEN job.status = 'RUNNING'
                                   THEN job.lease_expires_at
                               ELSE GREATEST(
                                   job.created_at,
                                   job.next_attempt_at
                               )
                           END AS ready_at
                      FROM push_quality_dataset_export_jobs job
                      CROSS JOIN observed
                     WHERE job.worker_eligible
                       AND job.retention_expires_at > observed.now
                       AND (
                           job.status = 'PENDING'
                           AND job.next_attempt_at <= observed.now
                           OR job.status = 'RUNNING'
                           AND job.lease_expires_at <= observed.now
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
            .map((row, ignored) -> new QueueSnapshot(
                required(row, "queue_depth", Number.class).longValue(),
                Duration.ofSeconds(
                    required(
                        row,
                        "oldest_ready_age_seconds",
                        Number.class
                    ).longValue()
                ),
                required(row, "observed_at", OffsetDateTime.class).toInstant()
            ))
            .one();
    }

    private Mono<CreateOrReplay> findIdempotencyReplay(NewExportJob requested) {
        return database.sql("""
                SELECT id AS export_job_id, dataset_id, request_fingerprint
                  FROM push_quality_dataset_export_jobs
                 WHERE project_id = :projectId
                   AND created_by = :actor
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", requested.projectId())
            .bind("actor", requested.actor())
            .bind("idempotencyKeyHash", requested.idempotencyKeyHash())
            .map((row, ignored) -> new IdempotencyReplay(
                required(row, "export_job_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "request_fingerprint", String.class)
            ))
            .one()
            .flatMap(existing -> findJob(
                requested.projectId(),
                existing.datasetId(),
                existing.exportJobId()
            ).map(stored -> new CreateOrReplay(
                stored,
                false,
                existing.requestFingerprint().equals(
                    requested.requestFingerprint()
                )
            )));
    }

    private ExportJob job(Row row) {
        OffsetDateTime completedAt = row.get(
            "completed_at",
            OffsetDateTime.class
        );
        UUID projectId = required(row, "project_id", UUID.class);
        OracleProfile oracleProfile = OracleProfile.valueOf(
            required(row, "oracle_profile", String.class)
        );
        return new ExportJob(
            required(row, "export_job_id", UUID.class),
            projectId,
            required(row, "dataset_id", UUID.class),
            required(row, "resolved_revision", Long.class),
            ExportFormat.valueOf(required(row, "export_format", String.class)),
            oracleProfile,
            required(row, "query_fingerprint", String.class),
            querySpec(row),
            required(row, "export_contract_version", String.class),
            ExportStatus.valueOf(required(row, "status", String.class)),
            row.get("exported_row_count", Integer.class),
            row.get("artifact_sha256", String.class),
            row.get("artifact_size_bytes", Long.class),
            row.get("manifest_sha256", String.class),
            row.get("failure_code", String.class),
            required(row, "created_at", OffsetDateTime.class).toInstant(),
            completedAt == null ? null : completedAt.toInstant(),
            required(row, "retention_expires_at", OffsetDateTime.class).toInstant(),
            workerAuthorization(row, projectId, oracleProfile)
        );
    }

    private ObjectNode querySpec(Row row) {
        String payload = required(row, "query_spec_json", String.class);
        try {
            JsonNode parsed = mapper.readTree(payload);
            if (parsed == null || !parsed.isObject()) {
                throw new IllegalStateException(
                    "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID"
                );
            }
            return (ObjectNode) parsed;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID",
                error
            );
        }
    }

    private Json json(JsonNode value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_QUERY_SPEC_SERIALIZATION_FAILED",
                error
            );
        }
    }

    private static DatabaseClient.GenericExecuteSpec bindAuthorization(
        DatabaseClient.GenericExecuteSpec statement,
        WorkerAuthorization authorization
    ) {
        if (authorization == null) {
            return statement
                .bindNull("authorizationActorUserId", UUID.class)
                .bindNull("authorizationStamp", String.class)
                .bindNull("authorizationCapturedAt", OffsetDateTime.class)
                .bindNull("oracleAuthorizationStamp", String.class)
                .bindNull(
                    "oracleAuthorizationCapturedAt",
                    OffsetDateTime.class
                );
        }
        BackgroundAuthorizationSnapshot read = authorization.readAuthorization();
        BackgroundAuthorizationSnapshot oracle =
            authorization.oracleAuthorization();
        DatabaseClient.GenericExecuteSpec bound = statement
            .bind("authorizationActorUserId", read.actorUserId())
            .bind("authorizationStamp", read.authorizationStamp())
            .bind("authorizationCapturedAt", read.capturedAt());
        bound = bindNullable(
            bound,
            "oracleAuthorizationStamp",
            oracle == null ? null : oracle.authorizationStamp(),
            String.class
        );
        return bindNullable(
            bound,
            "oracleAuthorizationCapturedAt",
            oracle == null ? null : oracle.capturedAt(),
            OffsetDateTime.class
        );
    }

    private static WorkerAuthorization workerAuthorization(
        Row row,
        UUID projectId,
        OracleProfile oracleProfile
    ) {
        UUID actorUserId = row.get("authorization_actor_user_id", UUID.class);
        String stamp = row.get("authorization_stamp", String.class);
        OffsetDateTime capturedAt = row.get(
            "authorization_captured_at",
            OffsetDateTime.class
        );
        String oracleStamp = row.get(
            "oracle_authorization_stamp",
            String.class
        );
        OffsetDateTime oracleCapturedAt = row.get(
            "oracle_authorization_captured_at",
            OffsetDateTime.class
        );
        if (actorUserId == null
            && stamp == null
            && capturedAt == null
            && oracleStamp == null
            && oracleCapturedAt == null) {
            return null;
        }
        BackgroundAuthorizationSnapshot read =
            new BackgroundAuthorizationSnapshot(
                requiredAuthorization(actorUserId, "authorization_actor_user_id"),
                requiredAuthorization(stamp, "authorization_stamp"),
                "PUSH_QUALITY_DATASET_READ",
                AuthorizationResourceScope.project(projectId.toString()),
                requiredAuthorization(
                    capturedAt,
                    "authorization_captured_at"
                ).toInstant()
            );
        BackgroundAuthorizationSnapshot oracle = oracleProfile
            == OracleProfile.PRIVILEGED
            ? new BackgroundAuthorizationSnapshot(
                read.actorUserId(),
                requiredAuthorization(
                    oracleStamp,
                    "oracle_authorization_stamp"
                ),
                "PUSH_QUALITY_ORACLE_READ",
                AuthorizationResourceScope.project(projectId.toString()),
                requiredAuthorization(
                    oracleCapturedAt,
                    "oracle_authorization_captured_at"
                ).toInstant()
            )
            : null;
        if (oracleProfile == OracleProfile.REDACTED
            && (oracleStamp != null || oracleCapturedAt != null)) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_AUTHORIZATION_ROW_INVALID"
            );
        }
        return new WorkerAuthorization(read, oracle);
    }

    private static <T> T requiredAuthorization(T value, String column) {
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_AUTHORIZATION_ROW_INVALID:" + column
            );
        }
        return value;
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        Object value,
        Class<?> type
    ) {
        return value == null
            ? statement.bindNull(name, type)
            : statement.bind(name, value);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_EXPORT_ROW_INVALID:" + column
            );
        }
        return value;
    }

    private static void requireCoordinates(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
        Objects.requireNonNull(exportJobId, "exportJobId");
    }

    private static String leaseOwner(String value) {
        return text(value, "leaseOwner", 255);
    }

    private static String failureCode(String value) {
        String normalized = text(value, "failureCode", 120);
        if (!normalized.matches("[A-Z][A-Z0-9_]{2,119}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_FAILURE_CODE_INVALID"
            );
        }
        return normalized;
    }

    private static long leaseMillis(Duration duration) {
        Objects.requireNonNull(duration, "leaseDuration");
        if (duration.compareTo(Duration.ofSeconds(5)) < 0
            || duration.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_LEASE_DURATION_INVALID"
            );
        }
        return duration.toMillis();
    }

    private static long retryMillis(Duration duration) {
        Objects.requireNonNull(duration, "retryDelay");
        if (duration.isNegative()
            || duration.isZero()
            || duration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_RETRY_DELAY_INVALID"
            );
        }
        return duration.toMillis();
    }

    private static String text(
        String value,
        String field,
        int maximumLength
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private record IdempotencyReplay(
        UUID exportJobId,
        UUID datasetId,
        String requestFingerprint
    ) {
    }

    private static final String EXPORT_CONTRACT_VERSION =
        "push-dataset-export-v1";
}
