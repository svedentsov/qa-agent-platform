package com.svedentsov.qa.audit.export;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresAuditExportJobRepository implements AuditExportJobRepository {

    private static final String COLUMNS = """
            job_id, requester_id, scope_snapshot::text AS scope_json, scope_hash,
            filter_snapshot::text AS filter_json, filter_hash, snapshot_at,
            export_format, export_timezone, status, row_count, byte_count,
            artifact_ref, artifact_digest, download_token_hash, download_count,
            failure_code, created_at, started_at, completed_at, expires_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresAuditExportJobRepository(DatabaseClient database, ObjectMapper objectMapper) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<Void> create(AuditExportJob job) {
        return database.sql("""
                        INSERT INTO audit_export_jobs (
                            job_id, requester_id, scope_snapshot, scope_hash,
                            filter_snapshot, filter_hash, snapshot_at,
                            export_format, export_timezone, status,
                            download_token_hash, created_at, expires_at, updated_at
                        ) VALUES (
                            :jobId, :requesterId, CAST(:scope AS jsonb), :scopeHash,
                            CAST(:filter AS jsonb), :filterHash, :snapshotAt,
                            :format, :timezone, 'PENDING',
                            :tokenHash, :createdAt, :expiresAt, :createdAt
                        )
                        """)
                .bind("jobId", job.jobId())
                .bind("requesterId", job.requesterId())
                .bind("scope", json(job.authorizedScope()))
                .bind("scopeHash", job.scopeHash())
                .bind("filter", json(job.filter()))
                .bind("filterHash", job.filterHash())
                .bind("snapshotAt", timestamp(job.snapshotAt()))
                .bind("format", job.format().name())
                .bind("timezone", job.timezone())
                .bind("tokenHash", job.downloadTokenHash())
                .bind("createdAt", timestamp(job.createdAt()))
                .bind("expiresAt", timestamp(job.expiresAt()))
                .fetch().rowsUpdated()
                .flatMap(count -> count == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException("Audit export job was not created")));
    }

    @Override
    public Mono<AuditExportJob> findOwned(UUID jobId, String requesterId) {
        return database.sql("SELECT " + COLUMNS + " FROM audit_export_jobs"
                        + " WHERE job_id = :jobId AND requester_id = :requesterId")
                .bind("jobId", jobId)
                .bind("requesterId", requesterId)
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<AuditExportJob> claimNext(String leaseOwner, Instant now, Duration lease) {
        return database.sql("""
                        WITH candidate AS (
                            SELECT job_id
                              FROM audit_export_jobs
                             WHERE expires_at > :now
                               AND (status = 'PENDING'
                                    OR (status = 'PROCESSING' AND lease_until < :now))
                             ORDER BY created_at, job_id
                             FOR UPDATE SKIP LOCKED
                             LIMIT 1
                        )
                        UPDATE audit_export_jobs job
                           SET status = 'PROCESSING',
                               lease_owner = :leaseOwner,
                               lease_until = :leaseUntil,
                               started_at = COALESCE(started_at, :now),
                               updated_at = :now
                          FROM candidate
                         WHERE job.job_id = candidate.job_id
                        RETURNING %s
                        """.formatted(prefixedColumns("job")))
                .bind("now", timestamp(now))
                .bind("leaseOwner", leaseOwner)
                .bind("leaseUntil", timestamp(now.plus(lease)))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<Boolean> complete(
            UUID jobId,
            String leaseOwner,
            int rowCount,
            long byteCount,
            String artifactRef,
            String artifactDigest,
            Instant completedAt
    ) {
        return database.sql("""
                        UPDATE audit_export_jobs
                           SET status = 'COMPLETED', row_count = :rowCount, byte_count = :byteCount,
                               artifact_ref = :artifactRef, artifact_digest = :artifactDigest,
                               completed_at = :completedAt, updated_at = :completedAt,
                               lease_owner = NULL, lease_until = NULL
                         WHERE job_id = :jobId AND status = 'PROCESSING'
                           AND lease_owner = :leaseOwner
                        """)
                .bind("jobId", jobId)
                .bind("leaseOwner", leaseOwner)
                .bind("rowCount", rowCount)
                .bind("byteCount", byteCount)
                .bind("artifactRef", artifactRef)
                .bind("artifactDigest", artifactDigest)
                .bind("completedAt", timestamp(completedAt))
                .fetch().rowsUpdated().map(count -> count == 1);
    }

    @Override
    public Mono<Boolean> fail(UUID jobId, String leaseOwner, String failureCode, Instant failedAt) {
        return database.sql("""
                        UPDATE audit_export_jobs
                           SET status = 'FAILED', failure_code = :failureCode,
                               lease_owner = NULL, lease_until = NULL,
                               artifact_cleanup_pending = TRUE, updated_at = :failedAt
                         WHERE job_id = :jobId AND status = 'PROCESSING'
                           AND lease_owner = :leaseOwner
                        """)
                .bind("jobId", jobId)
                .bind("leaseOwner", leaseOwner)
                .bind("failureCode", failureCode)
                .bind("failedAt", timestamp(failedAt))
                .fetch().rowsUpdated().map(count -> count == 1);
    }

    @Override
    public Mono<AuditExportJob> cancel(UUID jobId, String requesterId, Instant cancelledAt) {
        return database.sql("""
                        UPDATE audit_export_jobs
                           SET status = 'CANCELLED', lease_owner = NULL, lease_until = NULL,
                               artifact_cleanup_pending = TRUE, updated_at = :cancelledAt
                         WHERE job_id = :jobId AND requester_id = :requesterId
                           AND status IN ('PENDING', 'PROCESSING')
                        RETURNING %s
                        """.formatted(COLUMNS))
                .bind("jobId", jobId)
                .bind("requesterId", requesterId)
                .bind("cancelledAt", timestamp(cancelledAt))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<AuditExportJob> claimDownload(
            UUID jobId,
            String requesterId,
            String tokenHash,
            Instant downloadedAt
    ) {
        return database.sql("""
                        UPDATE audit_export_jobs
                           SET status = 'DOWNLOADED', download_count = download_count + 1,
                               artifact_cleanup_pending = TRUE, updated_at = :downloadedAt
                         WHERE job_id = :jobId AND requester_id = :requesterId
                           AND download_token_hash = :tokenHash
                           AND status = 'COMPLETED' AND download_count = 0
                           AND expires_at > :downloadedAt
                        RETURNING %s
                        """.formatted(COLUMNS))
                .bind("jobId", jobId)
                .bind("requesterId", requesterId)
                .bind("tokenHash", tokenHash)
                .bind("downloadedAt", timestamp(downloadedAt))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<List<AuditExportJob>> expireDue(Instant now, int limit) {
        if (limit < 1 || limit > 500) {
            return Mono.error(new IllegalArgumentException("Audit export expiry batch must be between 1 and 500"));
        }
        return database.sql("""
                        WITH candidate AS (
                            SELECT job_id
                              FROM audit_export_jobs
                             WHERE expires_at <= :now
                               AND status IN ('PENDING', 'PROCESSING', 'COMPLETED')
                             ORDER BY expires_at, job_id
                             FOR UPDATE SKIP LOCKED
                             LIMIT :limit
                        )
                        UPDATE audit_export_jobs job
                           SET status = 'EXPIRED', lease_owner = NULL, lease_until = NULL,
                               artifact_cleanup_pending = TRUE, updated_at = :now
                          FROM candidate
                         WHERE job.job_id = candidate.job_id
                        RETURNING %s
                        """.formatted(prefixedColumns("job")))
                .bind("now", timestamp(now))
                .bind("limit", limit)
                .map((row, metadata) -> map(row))
                .all().collectList();
    }

    @Override
    public Mono<List<AuditExportJob>> artifactsAwaitingCleanup(int limit) {
        validateCleanupBatch(limit);
        int recheckLimit = limit > 1 ? Math.max(1, limit / 10) : 0;
        int pendingLimit = limit - recheckLimit;
        return database.sql("""
                        WITH candidate AS (
                            (SELECT job_id, 0 AS priority
                               FROM audit_export_jobs
                              WHERE artifact_cleanup_pending = TRUE
                              ORDER BY updated_at, job_id
                              LIMIT :pendingLimit)
                            UNION ALL
                            (SELECT job_id, 1 AS priority
                               FROM audit_export_jobs
                              WHERE artifact_cleanup_pending = FALSE
                                AND status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
                              ORDER BY artifact_cleaned_at NULLS FIRST, updated_at, job_id
                              LIMIT :recheckLimit)
                        )
                        SELECT %s
                          FROM audit_export_jobs job
                          JOIN candidate ON candidate.job_id = job.job_id
                         ORDER BY candidate.priority, job.updated_at, job.job_id
                        """.formatted(prefixedColumns("job")))
                .bind("pendingLimit", pendingLimit)
                .bind("recheckLimit", recheckLimit)
                .map((row, metadata) -> map(row))
                .all()
                .collectList();
    }

    @Override
    public Mono<Boolean> markArtifactCleaned(UUID jobId, Instant cleanedAt) {
        return database.sql("""
                        WITH candidate AS (
                            SELECT artifact_cleanup_pending AS was_pending
                              FROM audit_export_jobs
                             WHERE job_id = :jobId
                               AND status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
                             FOR UPDATE
                        )
                        UPDATE audit_export_jobs job
                           SET artifact_cleanup_pending = FALSE,
                               artifact_cleaned_at = :cleanedAt
                          FROM candidate
                         WHERE job.job_id = :jobId
                        RETURNING candidate.was_pending
                        """)
                .bind("jobId", jobId)
                .bind("cleanedAt", timestamp(cleanedAt))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("was_pending", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    @Override
    public Mono<AuditExportBacklogSnapshot> backlog(Instant now) {
        return database.sql("""
                        SELECT count(*) AS backlog,
                               count(*) FILTER (WHERE expires_at <= :now) AS overdue,
                               COALESCE(max(EXTRACT(EPOCH FROM (:now - created_at))), 0) AS oldest_age
                          FROM audit_export_jobs
                         WHERE status IN ('PENDING', 'PROCESSING')
                        """)
                .bind("now", timestamp(now))
                .map((row, metadata) -> new AuditExportBacklogSnapshot(
                        required(row.get("backlog", Number.class), "backlog").longValue(),
                        required(row.get("overdue", Number.class), "overdue").longValue(),
                        Math.max(0L, required(row.get("oldest_age", Number.class), "oldest_age").longValue())
                ))
                .one();
    }

    @Override
    public Mono<Long> purgeTerminalBefore(Instant cutoff, int limit) {
        if (limit < 1 || limit > 500) {
            return Mono.error(new IllegalArgumentException(
                    "Audit export metadata purge batch must be between 1 and 500"
            ));
        }
        return database.sql("""
                        WITH candidate AS (
                            SELECT job_id
                              FROM audit_export_jobs
                             WHERE status IN ('FAILED', 'CANCELLED', 'EXPIRED', 'DOWNLOADED')
                               AND updated_at < :cutoff
                               AND artifact_cleanup_pending = FALSE
                             ORDER BY updated_at, job_id
                             LIMIT :limit
                        )
                        DELETE FROM audit_export_jobs job
                         USING candidate
                         WHERE job.job_id = candidate.job_id
                        """)
                .bind("cutoff", timestamp(cutoff))
                .bind("limit", limit)
                .fetch().rowsUpdated();
    }

    private static void validateCleanupBatch(int limit) {
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                    "Audit export artifact cleanup batch must be between 1 and 500"
            );
        }
    }

    private AuditExportJob map(io.r2dbc.spi.Row row) {
        return new AuditExportJob(
                required(row.get("job_id", UUID.class), "job_id"),
                required(row.get("requester_id", String.class), "requester_id"),
                read(required(row.get("scope_json", String.class), "scope_json"), AuditAuthorizedScope.class),
                required(row.get("scope_hash", String.class), "scope_hash").trim(),
                read(required(row.get("filter_json", String.class), "filter_json"), AuditQueryFilter.class),
                required(row.get("filter_hash", String.class), "filter_hash").trim(),
                instant(required(row.get("snapshot_at", OffsetDateTime.class), "snapshot_at")),
                AuditExportFormat.valueOf(required(row.get("export_format", String.class), "export_format")),
                required(row.get("export_timezone", String.class), "export_timezone"),
                AuditExportStatus.valueOf(required(row.get("status", String.class), "status")),
                required(row.get("row_count", Number.class), "row_count").intValue(),
                required(row.get("byte_count", Number.class), "byte_count").longValue(),
                row.get("artifact_ref", String.class), trim(row.get("artifact_digest", String.class)),
                required(row.get("download_token_hash", String.class), "download_token_hash").trim(),
                required(row.get("download_count", Number.class), "download_count").intValue(),
                row.get("failure_code", String.class),
                instant(required(row.get("created_at", OffsetDateTime.class), "created_at")),
                nullableInstant(row.get("started_at", OffsetDateTime.class)),
                nullableInstant(row.get("completed_at", OffsetDateTime.class)),
                instant(required(row.get("expires_at", OffsetDateTime.class), "expires_at"))
        );
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Audit export snapshot serialization failed", exception);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return objectMapper.readValue(value, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Persisted Audit export snapshot is invalid", exception);
        }
    }

    private static String prefixedColumns(String alias) {
        java.util.regex.Pattern column = java.util.regex.Pattern.compile(
                "(?m)(^\\s*|,\\s*)([a-z][a-z0-9_]*)(::text)?"
        );
        return column.matcher(COLUMNS).replaceAll(match -> match.group(1) + alias + "."
                + match.group(2) + (match.group(3) == null ? "" : match.group(3)));
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime value) {
        return value.toInstant();
    }

    private static Instant nullableInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static <T> T required(T value, String name) {
        return Objects.requireNonNull(value, "Missing Audit export column " + name);
    }
}
