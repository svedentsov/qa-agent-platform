package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Repository
public class DatabaseSourceIngestionRepository implements SourceIngestionRepository {

    private static final String EXHAUSTED_LEASE_CODE = "LEASE_EXPIRED_AFTER_MAX_ATTEMPTS";

    private final DatabaseClient databaseClient;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public DatabaseSourceIngestionRepository(DatabaseClient databaseClient) {
        this(databaseClient, new SystemOrchestrationTimeSource(), new SystemOrchestrationIdSource());
    }

    @Autowired
    public DatabaseSourceIngestionRepository(
            DatabaseClient databaseClient,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<SourceIngestionOutboxEvent> enqueue(
            UUID sourceId,
            UUID versionId,
            SourceIngestionStage stage,
            String payloadJson,
            Instant availableAt,
            int maxAttempts
    ) {
        requireUuid(sourceId, "sourceId");
        requireUuid(versionId, "versionId");
        Objects.requireNonNull(stage, "stage");
        String payload = requireJsonObject(payloadJson, "payloadJson");
        Instant scheduledAt = Objects.requireNonNull(availableAt, "availableAt");
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
        String idempotencyKey = idempotencyKey(versionId, stage);
        return databaseClient.sql("""
                        INSERT INTO agent_source_ingestion_outbox (
                            event_id, source_id, version_id, stage, event_schema_version,
                            status, idempotency_key,
                            payload, available_at, max_attempts, created_at, updated_at
                        )
                        VALUES (
                            :eventId, :sourceId, :versionId, :stage, :eventSchemaVersion,
                            'PENDING', :idempotencyKey,
                            CASE
                                WHEN :stage = 'INDEXING' THEN
                                    CAST(:payload AS jsonb) || COALESCE((
                                        SELECT extraction.payload
                                        FROM agent_source_ingestion_outbox extraction
                                        WHERE extraction.version_id = :versionId
                                          AND extraction.stage = 'EXTRACTION'
                                    ), '{}'::jsonb)
                                ELSE CAST(:payload AS jsonb)
                            END,
                            :availableAt, :maxAttempts, :now, :now
                        )
                        ON CONFLICT (version_id, stage) DO UPDATE
                        SET idempotency_key = agent_source_ingestion_outbox.idempotency_key
                        RETURNING *
                        """)
                .bind("eventId", idSource.next("source-ingestion-event"))
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("stage", stage.name())
                .bind("eventSchemaVersion", SourceIngestionOutboxEvent.CURRENT_EVENT_SCHEMA_VERSION)
                .bind("idempotencyKey", idempotencyKey)
                .bind("payload", payload)
                .bind("availableAt", scheduledAt)
                .bind("maxAttempts", maxAttempts)
                .bind("now", timeSource.now())
                .map((row, metadata) -> mapOutbox(row))
                .one();
    }

    @Override
    public Mono<SourceIngestionOutboxEvent> claimNext(String workerId, Instant now, Duration leaseTtl) {
        String worker = requireNonBlank(workerId, "workerId");
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Duration ttl = Objects.requireNonNull(leaseTtl, "leaseTtl");
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("leaseTtl must be positive");
        }
        UUID claimToken = idSource.next("source-ingestion-claim");
        return databaseClient.sql("""
                        WITH exhausted AS (
                            UPDATE agent_source_ingestion_outbox
                            SET status = 'DEAD_LETTER',
                                claimed_by = NULL,
                                claim_token = NULL,
                                claimed_at = NULL,
                                lease_expires_at = NULL,
                                last_error_code = :exhaustedCode,
                                last_error_message = 'Claim lease expired after the maximum number of attempts.',
                                updated_at = :now,
                                dead_lettered_at = :now,
                                optimistic_version = optimistic_version + 1
                            WHERE status = 'CLAIMED'
                              AND lease_expires_at <= :now
                              AND attempt_count >= max_attempts
                            RETURNING event_id, source_id, version_id, stage
                        ),
                        exhausted_versions AS (
                            UPDATE agent_source_versions AS source_version
                            SET status = 'FAILED',
                                failure_code = CASE exhausted.stage
                                    WHEN 'EXTRACTION' THEN 'EXTRACTION_FAILED'
                                    ELSE 'INDEXING_FAILED'
                                END,
                                failure_message = 'Ingestion claim lease expired after the maximum number of attempts.',
                                ready_at = NULL,
                                updated_at = GREATEST(
                                    source_version.created_at,
                                    source_version.updated_at,
                                    :now
                                )
                            FROM exhausted
                            WHERE source_version.source_id = exhausted.source_id
                              AND source_version.version_id = exhausted.version_id
                              AND (
                                  (exhausted.stage = 'EXTRACTION' AND source_version.status IN ('UPLOADED', 'EXTRACTING'))
                                  OR (exhausted.stage = 'INDEXING' AND source_version.status = 'INDEXING')
                              )
                            RETURNING source_version.version_id
                        ),
                        candidate AS (
                            SELECT event_id
                            FROM agent_source_ingestion_outbox
                            WHERE attempt_count < max_attempts
                              AND (
                                  (status IN ('PENDING', 'RETRY_WAIT') AND available_at <= :now)
                                  OR (status = 'CLAIMED' AND lease_expires_at <= :now)
                              )
                            ORDER BY available_at, created_at, event_id
                            FOR UPDATE SKIP LOCKED
                            LIMIT 1
                        )
                        UPDATE agent_source_ingestion_outbox AS outbox
                        SET status = 'CLAIMED',
                            claimed_by = :workerId,
                            claim_token = :claimToken,
                            claimed_at = :now,
                            lease_expires_at = :leaseExpiresAt,
                            attempt_count = outbox.attempt_count + 1,
                            updated_at = :now,
                            completed_at = NULL,
                            dead_lettered_at = NULL,
                            optimistic_version = outbox.optimistic_version + 1
                        FROM candidate
                        WHERE outbox.event_id = candidate.event_id
                        RETURNING outbox.*
                        """)
                .bind("exhaustedCode", EXHAUSTED_LEASE_CODE)
                .bind("now", claimedAt)
                .bind("workerId", worker)
                .bind("claimToken", claimToken)
                .bind("leaseExpiresAt", claimedAt.plus(ttl))
                .map((row, metadata) -> mapOutbox(row))
                .one();
    }

    @Override
    public Mono<Boolean> renewClaimLease(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant now,
            Instant leaseExpiresAt
    ) {
        validateClaimCas(eventId, claimToken, expectedOptimisticVersion);
        Instant renewedAt = Objects.requireNonNull(now, "now");
        Instant renewedUntil = Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
        if (!renewedUntil.isAfter(renewedAt)) {
            throw new IllegalArgumentException("leaseExpiresAt must be after now");
        }
        return databaseClient.sql("""
                        UPDATE agent_source_ingestion_outbox
                        SET lease_expires_at = :leaseExpiresAt,
                            updated_at = :now
                        WHERE event_id = :eventId
                          AND status = 'CLAIMED'
                          AND claim_token = :claimToken
                          AND optimistic_version = :expectedVersion
                          AND lease_expires_at > :now
                        """)
                .bind("leaseExpiresAt", renewedUntil)
                .bind("now", renewedAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion)
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    @Override
    public Mono<SourceIngestionOutboxEvent> completeClaim(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant now
    ) {
        validateClaimCas(eventId, claimToken, expectedOptimisticVersion);
        Instant completedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        UPDATE agent_source_ingestion_outbox
                        SET status = 'COMPLETED',
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            lease_expires_at = NULL,
                            updated_at = :now,
                            completed_at = :now,
                            dead_lettered_at = NULL,
                            optimistic_version = optimistic_version + 1
                        WHERE event_id = :eventId
                          AND status = 'CLAIMED'
                          AND claim_token = :claimToken
                          AND optimistic_version = :expectedVersion
                          AND lease_expires_at > :now
                        RETURNING *
                        """)
                .bind("now", completedAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion)
                .map((row, metadata) -> mapOutbox(row))
                .one();
    }

    @Override
    public Mono<SourceIngestionOutboxEvent> retryOrDeadLetter(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant nextAvailableAt,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        validateClaimCas(eventId, claimToken, expectedOptimisticVersion);
        Instant failedAt = Objects.requireNonNull(now, "now");
        Instant retryAt = Objects.requireNonNull(nextAvailableAt, "nextAvailableAt");
        if (retryAt.isBefore(failedAt)) {
            throw new IllegalArgumentException("nextAvailableAt must not be before now");
        }
        String code = requireNonBlank(errorCode, "errorCode");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_ingestion_outbox
                        SET status = CASE
                                WHEN attempt_count >= max_attempts THEN 'DEAD_LETTER'
                                ELSE 'RETRY_WAIT'
                            END,
                            available_at = CASE
                                WHEN attempt_count >= max_attempts THEN available_at
                                ELSE :nextAvailableAt
                            END,
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            lease_expires_at = NULL,
                            last_error_code = :errorCode,
                            last_error_message = :errorMessage,
                            updated_at = :now,
                            completed_at = NULL,
                            dead_lettered_at = CASE
                                WHEN attempt_count >= max_attempts THEN :now
                                ELSE NULL
                            END,
                            optimistic_version = optimistic_version + 1
                        WHERE event_id = :eventId
                          AND status = 'CLAIMED'
                          AND claim_token = :claimToken
                          AND optimistic_version = :expectedVersion
                          AND lease_expires_at > :now
                        RETURNING *
                        """)
                .bind("nextAvailableAt", retryAt)
                .bind("errorCode", code)
                .bind("now", failedAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion);
        spec = bindNullable(spec, "errorMessage", trimToNull(errorMessage), String.class);
        return spec.map((row, metadata) -> mapOutbox(row)).one();
    }

    @Override
    public Mono<SourceIngestionOutboxEvent> deadLetterClaim(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        validateClaimCas(eventId, claimToken, expectedOptimisticVersion);
        String code = requireNonBlank(errorCode, "errorCode");
        Instant deadLetteredAt = Objects.requireNonNull(now, "now");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_ingestion_outbox
                        SET status = 'DEAD_LETTER',
                            claimed_by = NULL,
                            claim_token = NULL,
                            claimed_at = NULL,
                            lease_expires_at = NULL,
                            last_error_code = :errorCode,
                            last_error_message = :errorMessage,
                            updated_at = :now,
                            completed_at = NULL,
                            dead_lettered_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE event_id = :eventId
                          AND status = 'CLAIMED'
                          AND claim_token = :claimToken
                          AND optimistic_version = :expectedVersion
                          AND lease_expires_at > :now
                        RETURNING *
                        """)
                .bind("errorCode", code)
                .bind("now", deadLetteredAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion);
        spec = bindNullable(spec, "errorMessage", trimToNull(errorMessage), String.class);
        return spec.map((row, metadata) -> mapOutbox(row)).one();
    }

    @Override
    public Mono<SourceLifecycleStatus> findVersionStatus(UUID sourceId, UUID versionId) {
        requireUuid(sourceId, "sourceId");
        requireUuid(versionId, "versionId");
        return databaseClient.sql("""
                        SELECT status
                        FROM agent_source_versions
                        WHERE source_id = :sourceId AND version_id = :versionId
                        """)
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .map((row, metadata) -> SourceLifecycleStatus.valueOf(row.get("status", String.class)))
                .one();
    }

    @Override
    public Mono<Boolean> transitionVersion(
            UUID sourceId,
            UUID versionId,
            SourceLifecycleStatus expectedStatus,
            SourceLifecycleStatus nextStatus,
            SourceFailureCode failureCode,
            String failureMessage,
            Instant now
    ) {
        requireUuid(sourceId, "sourceId");
        requireUuid(versionId, "versionId");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(nextStatus, "nextStatus");
        Instant changedAt = Objects.requireNonNull(now, "now");
        boolean failureState = nextStatus == SourceLifecycleStatus.FAILED
                || nextStatus == SourceLifecycleStatus.QUARANTINED;
        if (failureState != (failureCode != null)) {
            throw new IllegalArgumentException("failureCode is required only for FAILED or QUARANTINED status");
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_versions
                        SET status = :nextStatus,
                            failure_code = :failureCode,
                            failure_message = :failureMessage,
                            ready_at = CASE
                                WHEN :nextStatus = 'READY' THEN GREATEST(created_at, updated_at, :now)
                                ELSE NULL
                            END,
                            deleted_at = CASE
                                WHEN :nextStatus = 'DELETED' THEN GREATEST(created_at, updated_at, :now)
                                ELSE deleted_at
                            END,
                            updated_at = GREATEST(created_at, updated_at, :now)
                        WHERE source_id = :sourceId
                          AND version_id = :versionId
                          AND status = :expectedStatus
                        """)
                .bind("nextStatus", nextStatus.name())
                .bind("now", changedAt)
                .bind("sourceId", sourceId)
                .bind("versionId", versionId)
                .bind("expectedStatus", expectedStatus.name());
        spec = bindNullable(spec, "failureCode", failureCode == null ? null : failureCode.name(), String.class);
        spec = bindNullable(spec, "failureMessage", trimToNull(failureMessage), String.class);
        return spec.fetch().rowsUpdated().map(rows -> rows == 1);
    }

    @Override
    public Mono<SourceBackfillRun> startBackfill(String runKey, String checkpointJson, Instant now) {
        String key = requireNonBlank(runKey, "runKey");
        String checkpoint = requireJsonObject(checkpointJson, "checkpointJson");
        Instant startedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        INSERT INTO agent_source_backfill_runs (
                            run_id, run_key, status, checkpoint, started_at, created_at, updated_at
                        )
                        VALUES (:runId, :runKey, 'RUNNING', CAST(:checkpoint AS jsonb), :now, :now, :now)
                        ON CONFLICT (run_key) DO UPDATE
                        SET run_key = agent_source_backfill_runs.run_key
                        RETURNING *
                        """)
                .bind("runId", idSource.next("source-backfill-run"))
                .bind("runKey", key)
                .bind("checkpoint", checkpoint)
                .bind("now", startedAt)
                .map((row, metadata) -> mapBackfill(row))
                .one();
    }

    @Override
    public Mono<SourceBackfillRun> findBackfillByRunKey(String runKey) {
        String key = requireNonBlank(runKey, "runKey");
        return databaseClient.sql("""
                        SELECT *
                        FROM agent_source_backfill_runs
                        WHERE run_key = :runKey
                        """)
                .bind("runKey", key)
                .map((row, metadata) -> mapBackfill(row))
                .one();
    }

    @Override
    public Mono<SourceBackfillRun> incrementBackfill(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillCounters delta,
            String checkpointJson,
            Instant now
    ) {
        requireUuid(runId, "runId");
        validateExpectedVersion(expectedOptimisticVersion);
        SourceBackfillCounters increment = Objects.requireNonNull(delta, "delta");
        String checkpoint = requireJsonObject(checkpointJson, "checkpointJson");
        Instant changedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                        UPDATE agent_source_backfill_runs
                        SET discovered_count = discovered_count + :discovered,
                            migrated_count = migrated_count + :migrated,
                            reconciled_count = reconciled_count + :reconciled,
                            quarantined_count = quarantined_count + :quarantined,
                            failed_count = failed_count + :failed,
                            checkpoint = CAST(:checkpoint AS jsonb),
                            updated_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE run_id = :runId
                          AND status = 'RUNNING'
                          AND optimistic_version = :expectedVersion
                        RETURNING *
                        """)
                .bind("discovered", increment.discovered())
                .bind("migrated", increment.migrated())
                .bind("reconciled", increment.reconciled())
                .bind("quarantined", increment.quarantined())
                .bind("failed", increment.failed())
                .bind("checkpoint", checkpoint)
                .bind("now", changedAt)
                .bind("runId", runId)
                .bind("expectedVersion", expectedOptimisticVersion)
                .map((row, metadata) -> mapBackfill(row))
                .one();
    }

    @Override
    public Mono<SourceBackfillRun> finishBackfill(
            UUID runId,
            long expectedOptimisticVersion,
            SourceBackfillStatus status,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        requireUuid(runId, "runId");
        validateExpectedVersion(expectedOptimisticVersion);
        SourceBackfillStatus terminalStatus = Objects.requireNonNull(status, "status");
        if (!terminalStatus.terminal()) {
            throw new IllegalArgumentException("backfill finish status must be terminal");
        }
        String normalizedErrorCode = trimToNull(errorCode);
        if ((terminalStatus == SourceBackfillStatus.FAILED) != (normalizedErrorCode != null)) {
            throw new IllegalArgumentException("errorCode is required only for FAILED backfill runs");
        }
        Instant finishedAt = Objects.requireNonNull(now, "now");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE agent_source_backfill_runs
                        SET status = :status,
                            error_code = :errorCode,
                            error_message = :errorMessage,
                            finished_at = :now,
                            updated_at = :now,
                            optimistic_version = optimistic_version + 1
                        WHERE run_id = :runId
                          AND status = 'RUNNING'
                          AND optimistic_version = :expectedVersion
                        RETURNING *
                        """)
                .bind("status", terminalStatus.name())
                .bind("now", finishedAt)
                .bind("runId", runId)
                .bind("expectedVersion", expectedOptimisticVersion);
        spec = bindNullable(spec, "errorCode", normalizedErrorCode, String.class);
        spec = bindNullable(spec, "errorMessage", trimToNull(errorMessage), String.class);
        return spec.map((row, metadata) -> mapBackfill(row)).one();
    }

    static String idempotencyKey(UUID versionId, SourceIngestionStage stage) {
        return "source-version/" + versionId + "/" + stage.name().toLowerCase(Locale.ROOT);
    }

    private SourceIngestionOutboxEvent mapOutbox(Row row) {
        return new SourceIngestionOutboxEvent(
                row.get("event_id", UUID.class),
                row.get("source_id", UUID.class),
                row.get("version_id", UUID.class),
                SourceIngestionStage.valueOf(row.get("stage", String.class)),
                SourceIngestionEventType.valueOf(row.get("event_type", String.class)),
                row.get("event_schema_version", Integer.class),
                SourceOutboxStatus.valueOf(row.get("status", String.class)),
                row.get("idempotency_key", String.class),
                row.get("payload", String.class),
                instant(row, "available_at"),
                row.get("claimed_by", String.class),
                row.get("claim_token", UUID.class),
                instant(row, "claimed_at"),
                instant(row, "lease_expires_at"),
                row.get("attempt_count", Integer.class),
                row.get("max_attempts", Integer.class),
                row.get("last_error_code", String.class),
                row.get("last_error_message", String.class),
                instant(row, "created_at"),
                instant(row, "updated_at"),
                instant(row, "completed_at"),
                instant(row, "dead_lettered_at"),
                row.get("optimistic_version", Long.class)
        );
    }

    private SourceBackfillRun mapBackfill(Row row) {
        return new SourceBackfillRun(
                row.get("run_id", UUID.class),
                row.get("run_key", String.class),
                SourceBackfillStatus.valueOf(row.get("status", String.class)),
                new SourceBackfillCounters(
                        row.get("discovered_count", Long.class),
                        row.get("migrated_count", Long.class),
                        row.get("reconciled_count", Long.class),
                        row.get("quarantined_count", Long.class),
                        row.get("failed_count", Long.class)
                ),
                row.get("checkpoint", String.class),
                row.get("error_code", String.class),
                row.get("error_message", String.class),
                instant(row, "started_at"),
                instant(row, "finished_at"),
                instant(row, "created_at"),
                instant(row, "updated_at"),
                row.get("optimistic_version", Long.class)
        );
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static void validateClaimCas(UUID eventId, UUID claimToken, long expectedOptimisticVersion) {
        requireUuid(eventId, "eventId");
        requireUuid(claimToken, "claimToken");
        validateExpectedVersion(expectedOptimisticVersion);
    }

    private static void validateExpectedVersion(long expectedOptimisticVersion) {
        if (expectedOptimisticVersion < 0) {
            throw new IllegalArgumentException("expectedOptimisticVersion must be non-negative");
        }
    }

    private static UUID requireUuid(UUID value, String name) {
        return Objects.requireNonNull(value, name);
    }

    private static String requireJsonObject(String value, String name) {
        String normalized = requireNonBlank(value, name);
        if (!normalized.startsWith("{") || !normalized.endsWith("}")) {
            throw new IllegalArgumentException(name + " must be a JSON object");
        }
        return normalized;
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
