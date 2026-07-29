package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.ArtifactOrphanCursor;
import com.svedentsov.qa.pushquality.application.PushRetentionPort;
import com.svedentsov.qa.pushquality.application.PushRetentionPort.OrphanScanClaim;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ClaimedWork;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.NormalizedRowPage;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.ResourceCoordinates;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.SyncResult;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkPhase;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkStatus;
import com.svedentsov.qa.pushquality.domain.PushRetentionContracts.WorkType;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushRetentionContracts.POLICY_VERSION;

@Repository
public class PostgresPushRetentionRepository implements PushRetentionPort {

    private static final int MAX_BATCH = 500;
    private static final int MAX_LEASE_SECONDS = 300;
    private static final int MIN_LEASE_SECONDS = 5;
    private static final String ORPHAN_SCAN_KEY =
            "push-filesystem-orphans-v1";
    private static final String CLAIM_COLUMNS = """
            w.id AS id,
            w.policy_version AS policy_version,
            w.work_type AS work_type,
            w.project_id AS project_id,
            w.resource_id AS resource_id,
            w.run_id AS run_id,
            w.export_id AS export_id,
            w.phase AS phase,
            w.cursor AS cursor,
            w.attempt_count AS attempt_count,
            w.lease_owner AS lease_owner,
            w.lease_token AS lease_token,
            w.lease_expires_at AS lease_expires_at
            """;

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushRetentionRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<SyncResult> syncDueWork(Instant callerObservedAt, int limit) {
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        int boundedLimit = batchLimit(limit);
        Mono<SyncResult> work = enqueueFairArtifactWork(boundedLimit);
        return transactions.transactional(work);
    }

    @Override
    public Mono<List<ClaimedWork>> claimBatch(
            String leaseOwner,
            Instant callerObservedAt,
            Duration leaseDuration,
            int limit
    ) {
        String owner = leaseOwner(leaseOwner);
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        int leaseSeconds = leaseSeconds(leaseDuration);
        int boundedLimit = batchLimit(limit);
        Mono<List<ClaimedWork>> work = database.sql("""
                        WITH candidates AS (
                            SELECT w.id
                              FROM push_retention_work w
                             WHERE w.work_type IN (
                                       'DRAFT_SOURCE',
                                       'TERMINAL_SOURCE',
                                       'EXPORT_ARTIFACT',
                                       'SEMANTIC_BATCH_INPUT',
                                       'SEMANTIC_STAGE_RESULT'
                                   )
                               AND (
                                   (
                                       w.status IN ('PENDING', 'RETRY_WAIT')
                                       AND w.next_attempt_at
                                           <= clock_timestamp()
                                   )
                                   OR (
                                       w.status = 'CLAIMED'
                                       AND w.lease_expires_at
                                           <= clock_timestamp()
                                   )
                               )
                             ORDER BY w.next_attempt_at, w.created_at, w.id
                             FOR UPDATE SKIP LOCKED
                             LIMIT :limit
                        )
                        UPDATE push_retention_work w
                           SET status = 'CLAIMED',
                               attempt_count = w.attempt_count + 1,
                               lease_owner = :leaseOwner,
                               lease_token = gen_random_uuid(),
                               lease_expires_at = clock_timestamp()
                                   + (:leaseSeconds * INTERVAL '1 second'),
                               failure_code = NULL,
                               updated_at = clock_timestamp()
                          FROM candidates c
                         WHERE w.id = c.id
                        RETURNING
                        """ + CLAIM_COLUMNS)
                .bind("limit", boundedLimit)
                .bind("leaseOwner", owner)
                .bind("leaseSeconds", leaseSeconds)
                .map((row, metadata) -> mapClaim(row))
                .all()
                .collectList();
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> renewLease(
            ClaimedWork work,
            Instant callerObservedAt,
            Duration leaseDuration
    ) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        int seconds = leaseSeconds(leaseDuration);
        return database.sql("""
                        UPDATE push_retention_work
                           SET lease_expires_at = GREATEST(
                                   lease_expires_at,
                                   clock_timestamp()
                                       + (:leaseSeconds
                                           * INTERVAL '1 second')
                               ),
                               updated_at = GREATEST(
                                   updated_at,
                                   clock_timestamp()
                               )
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("leaseSeconds", seconds)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<com.svedentsov.qa.pushquality.application
            .PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return database.sql("""
                        WITH observed AS MATERIALIZED (
                            SELECT clock_timestamp() AS now
                        ), eligible AS (
                            SELECT CASE
                                       WHEN status = 'CLAIMED'
                                           THEN lease_expires_at
                                       ELSE GREATEST(created_at, next_attempt_at)
                                   END AS ready_at
                              FROM push_retention_work
                              CROSS JOIN observed
                             WHERE work_type IN (
                                       'DRAFT_SOURCE',
                                       'TERMINAL_SOURCE',
                                       'EXPORT_ARTIFACT',
                                       'SEMANTIC_BATCH_INPUT',
                                       'SEMANTIC_STAGE_RESULT'
                                   )
                               AND (
                                   (
                                       status IN ('PENDING', 'RETRY_WAIT')
                                       AND next_attempt_at <= observed.now
                                   )
                                   OR (
                                       status = 'CLAIMED'
                                       AND lease_expires_at <= observed.now
                                   )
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
                .map((row, metadata) ->
                        PostgresPushWorkerQueueSnapshotMapper.map(row))
                .one();
    }

    @Override
    public Mono<ResourceCoordinates> loadResourceCoordinates(ClaimedWork work) {
        Objects.requireNonNull(work, "work");
        return database.sql("""
                        SELECT w.project_id, w.resource_id, w.run_id, w.export_id,
                               w.work_type,
                               CASE
                                   WHEN w.work_type IN (
                                       'DRAFT_SOURCE', 'TERMINAL_SOURCE'
                                   ) THEN r.source_artifact_uri
                                   WHEN w.work_type = 'EXPORT_ARTIFACT'
                                       THEN e.artifact_locator
                                   ELSE NULL
                               END AS artifact_locator,
                               CASE
                                   WHEN w.work_type IN (
                                       'DRAFT_SOURCE', 'TERMINAL_SOURCE',
                                       'RUN_METADATA'
                                   ) THEN r.source_state
                                   ELSE e.status
                               END AS resource_status,
                               r.status AS run_status,
                               r.source_state,
                               r.failure_code,
                               CASE w.work_type
                                   WHEN 'DRAFT_SOURCE' THEN r.draft_expires_at
                                   WHEN 'TERMINAL_SOURCE' THEN r.source_expires_at
                                   WHEN 'EXPORT_ARTIFACT' THEN e.expires_at
                                   WHEN 'RUN_METADATA' THEN r.metadata_expires_at
                                   WHEN 'EXPORT_METADATA' THEN e.metadata_expires_at
                               END AS due_at,
                               clock_timestamp() AS database_observed_at
                          FROM push_retention_work w
                          JOIN push_evaluation_runs r
                            ON r.project_id = w.project_id
                           AND r.id = w.run_id
                          LEFT JOIN push_evaluation_exports e
                            ON e.project_id = w.project_id
                           AND e.id = w.export_id
                         WHERE w.id = :workId
                           AND w.project_id = :projectId
                           AND w.resource_id = :resourceId
                           AND w.status = 'CLAIMED'
                           AND w.lease_owner = :leaseOwner
                           AND w.lease_token = :leaseToken
                           AND w.lease_expires_at > clock_timestamp()
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .map((row, metadata) -> new ResourceCoordinates(
                        row.get("project_id", UUID.class),
                        row.get("resource_id", UUID.class),
                        row.get("run_id", UUID.class),
                        row.get("export_id", UUID.class),
                        WorkType.valueOf(row.get("work_type", String.class)),
                        row.get("artifact_locator", String.class),
                        row.get("resource_status", String.class),
                        row.get("run_status", String.class),
                        row.get("source_state", String.class),
                        row.get("failure_code", String.class),
                        instant(row.get("due_at")),
                        instant(row.get("database_observed_at"))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality retention lease was lost"
                )));
    }

    @Override
    public Mono<Boolean> expireClaimedRunSource(
            ClaimedWork work,
            Instant callerObservedAt
    ) {
        requireSourceWork(work);
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        Mono<Boolean> mutation = lockWork(work).flatMap(locked -> {
            if (locked.status() == WorkStatus.COMPLETED) {
                return Mono.just(true);
            }
            return lockRun(work)
                    .flatMap(run -> validateSourceExpiry(work, run)
                            ? expireRunAndChildren(work)
                            : Mono.error(new IllegalStateException(
                                    "Push Quality source is not eligible for expiry"
                            )));
        }).defaultIfEmpty(false);
        return transactions.transactional(mutation)
                .onErrorResume(
                        RetentionFenceLostException.class,
                        ignored -> Mono.just(false)
                );
    }

    @Override
    public Mono<Boolean> expireClaimedResource(
            ClaimedWork work,
            Instant callerObservedAt
    ) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        if (work.workType() == WorkType.DRAFT_SOURCE
                || work.workType() == WorkType.TERMINAL_SOURCE) {
            return expireClaimedRunSource(work, callerObservedAt);
        }
        if (work.workType() != WorkType.EXPORT_ARTIFACT) {
            return Mono.error(new IllegalArgumentException(
                    "Retention work does not address an artifact resource"
            ));
        }
        Mono<Boolean> mutation = lockWork(work).flatMap(locked -> {
            if (locked.status() == WorkStatus.COMPLETED) {
                return Mono.just(true);
            }
            if (locked.phase() != WorkPhase.DISCOVERED
                    && locked.phase() != WorkPhase.SOURCE_EXPIRED) {
                return Mono.error(new IllegalStateException(
                        "Export retention expiry phase is invalid"
                ));
            }
            return expireExport(work).then(markSourceExpired(work));
        }).defaultIfEmpty(false);
        return transactions.transactional(mutation)
                .onErrorResume(
                        RetentionFenceLostException.class,
                        ignored -> Mono.just(false)
                );
    }

    @Override
    public Mono<NormalizedRowPage> loadNormalizedRowIds(
            ClaimedWork work,
            long afterRowNumber,
            int limit
    ) {
        requireSourceWork(work);
        if (afterRowNumber < 0) {
            return Mono.error(new IllegalArgumentException(
                    "afterRowNumber cannot be negative"
            ));
        }
        int boundedLimit = batchLimit(limit);
        return liveClaim(work).flatMap(live -> {
            if (!live) {
                return Mono.error(new IllegalStateException(
                        "Push Quality retention lease was lost"
                ));
            }
            return database.sql("""
                            SELECT origin_row_id, row_number
                              FROM push_evaluation_rows
                             WHERE project_id = :projectId
                               AND run_id = :runId
                               AND row_number > :afterRowNumber
                             ORDER BY row_number
                             LIMIT :limit
                            """)
                    .bind("projectId", work.projectId())
                    .bind("runId", work.runId())
                    .bind("afterRowNumber", afterRowNumber)
                    .bind("limit", boundedLimit + 1)
                    .map((row, metadata) -> new RowCoordinate(
                            row.get("origin_row_id", UUID.class),
                            number(row.get("row_number"))
                    ))
                    .all()
                    .collectList()
                    .map(rows -> rowPage(rows, afterRowNumber, boundedLimit));
        });
    }

    @Override
    public Mono<Boolean> checkpoint(
            ClaimedWork work,
            WorkPhase phase,
            long cursor,
            Instant callerObservedAt,
            Duration renewedLeaseDuration
    ) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        if (work.workType() == WorkType.RUN_METADATA
                || work.workType() == WorkType.EXPORT_METADATA) {
            return Mono.error(new IllegalStateException(
                    "Metadata purge requires its dedicated retention owner"
            ));
        }
        if (phase != WorkPhase.SOURCE_EXPIRED
                && phase != WorkPhase.ARTIFACT_DELETED) {
            return Mono.error(new IllegalArgumentException(
                    "Artifact retention checkpoint phase is invalid"
            ));
        }
        if (cursor < 0) {
            return Mono.error(new IllegalArgumentException(
                    "Retention cursor cannot be negative"
            ));
        }
        int leaseSeconds = leaseSeconds(renewedLeaseDuration);
        return database.sql("""
                        UPDATE push_retention_work
                           SET phase = :phase,
                               cursor = :cursor,
                               lease_expires_at = GREATEST(
                                   lease_expires_at,
                                   clock_timestamp()
                                       + (:leaseSeconds
                                           * INTERVAL '1 second')
                               ),
                               updated_at = GREATEST(
                                   updated_at,
                                   clock_timestamp()
                               )
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND cursor <= :cursor
                           AND phase IN ('SOURCE_EXPIRED', 'ARTIFACT_DELETED')
                           AND (
                               phase = :phase
                               OR (
                                   phase = 'SOURCE_EXPIRED'
                                   AND :phase = 'ARTIFACT_DELETED'
                               )
                           )
                        """)
                .bind("phase", phase.name())
                .bind("cursor", cursor)
                .bind("leaseSeconds", leaseSeconds)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> finalizeClaimedDeletion(
            ClaimedWork work,
            Instant callerObservedAt
    ) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        if (work.workType() == WorkType.RUN_METADATA
                || work.workType() == WorkType.EXPORT_METADATA) {
            return Mono.error(new IllegalArgumentException(
                    "Metadata retention work is not artifact deletion"
            ));
        }
        Mono<Boolean> mutation = lockWork(work).flatMap(locked -> {
            if (locked.status() == WorkStatus.COMPLETED) {
                return Mono.just(true);
            }
            if (locked.phase() != WorkPhase.ARTIFACT_DELETED) {
                return Mono.error(new IllegalStateException(
                        "Retention artifact deletion was not checkpointed"
                ));
            }
            if (work.workType() == WorkType.EXPORT_ARTIFACT) {
                return clearExpiredExportLocator(work)
                        .then(completeClaim(
                                work,
                                WorkPhase.RESOURCE_DELETED
                        ));
            }
            return lockRun(work)
                    .flatMap(run -> sourceCanBeDeleted(work, run)
                            ? deleteRunVisibility(work)
                                    .then(completeClaim(
                                            work,
                                            WorkPhase.RESOURCE_DELETED
                                    ))
                            : Mono.error(new IllegalStateException(
                                    "Push Quality source was not logically expired"
                            )));
        }).defaultIfEmpty(false);
        return transactions.transactional(mutation)
                .onErrorResume(
                        RetentionFenceLostException.class,
                        ignored -> Mono.just(false)
                );
    }

    @Override
    public Mono<Boolean> complete(ClaimedWork work, Instant callerObservedAt) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        if (work.workType() == WorkType.RUN_METADATA
                || work.workType() == WorkType.EXPORT_METADATA) {
            return Mono.error(new IllegalStateException(
                    "Metadata purge requires its dedicated retention owner"
            ));
        }
        Mono<Boolean> mutation = lockWork(work)
                .flatMap(locked -> {
                    if (locked.status() == WorkStatus.COMPLETED) {
                        return Mono.just(true);
                    }
                    if (!completionPhase(work.workType(), locked.phase())) {
                        return Mono.error(new IllegalStateException(
                                "Push Quality retention work is not complete"
                        ));
                    }
                    return completeClaim(work, locked.phase());
                })
                .defaultIfEmpty(false);
        return transactions.transactional(mutation)
                .onErrorResume(
                        RetentionFenceLostException.class,
                        ignored -> Mono.just(false)
                );
    }

    @Override
    public Mono<Boolean> retry(
            ClaimedWork work,
            String failureCode,
            Duration delay,
            Instant callerObservedAt
    ) {
        Objects.requireNonNull(work, "work");
        String code = failureCode(failureCode);
        int delaySeconds = delaySeconds(delay);
        Objects.requireNonNull(callerObservedAt, "callerObservedAt");
        return database.sql("""
                        UPDATE push_retention_work
                           SET status = 'RETRY_WAIT',
                               next_attempt_at = clock_timestamp()
                                   + (:delaySeconds * INTERVAL '1 second'),
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               failure_code = :failureCode,
                               updated_at = clock_timestamp()
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("delaySeconds", delaySeconds)
                .bind("failureCode", code)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> runExists(UUID projectId, UUID runId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_evaluation_runs
                             WHERE project_id = :projectId
                               AND id = :runId
                        ) AS present
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("present", Boolean.class)
                ))
                .one();
    }

    @Override
    public Mono<Boolean> isStagingLeaseActive(
            UUID projectId,
            UUID runId,
            UUID leaseToken
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(leaseToken, "leaseToken");
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_evaluation_jobs
                             WHERE project_id = :projectId
                               AND run_id = :runId
                               AND status = 'CLAIMED'
                               AND lease_token = :leaseToken
                               AND lease_expires_at > clock_timestamp()
                        ) AS active
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("leaseToken", leaseToken)
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("active", Boolean.class)
                ))
                .one();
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
                        RETURNING cursor_key,
                                  lease_token,
                                  lease_expires_at,
                                  clock_timestamp() AS database_observed_at
                        """)
                .bind("leaseOwner", owner)
                .bind("leaseSeconds", leaseSeconds)
                .bind("scanKey", ORPHAN_SCAN_KEY)
                .map((row, metadata) -> {
                    String cursor = row.get("cursor_key", String.class);
                    return new OrphanScanClaim(
                            owner,
                            Objects.requireNonNull(
                                    row.get("lease_token", UUID.class),
                                    "lease_token"
                            ),
                            instant(row.get("lease_expires_at")),
                            instant(row.get("database_observed_at")),
                            cursor == null
                                    ? null
                                    : new ArtifactOrphanCursor(cursor)
                    );
                })
                .one();
    }

    @Override
    public Mono<Boolean> checkpointOrphanScan(
            OrphanScanClaim claim,
            ArtifactOrphanCursor nextExclusive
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
        return statement.fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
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

    @Override
    public Mono<Instant> databaseTime() {
        return database.sql("SELECT clock_timestamp() AS observed_at")
                .map((row, metadata) -> instant(row.get("observed_at")))
                .one();
    }

    private Mono<SyncResult> enqueueFairArtifactWork(int limit) {
        /*
         * nextval is intentionally non-transactional. Its unique ticket rotates
         * the remainder between resource classes across retries and concurrent
         * callers, so even valid batch sizes 1 and 2 cannot pin one class.
         * Floor quotas reserve per-class progress for larger batches; the
         * rotated reclaim pass then fills every unused slot.
         */
        return database.sql("""
                        SELECT mod(
                                   nextval('push_retention_sync_ticket_seq'),
                                   5
                               )::integer AS start_offset
                        """)
                .map((row, metadata) -> number(row.get("start_offset")))
                .one()
                .flatMap(startOffset -> {
                    List<WorkType> order =
                            rotatedArtifactTypes(startOffset);
                    ArtifactWorkQuotas quotas =
                            artifactWorkQuotas(limit, order);
                    return enqueueReservedCapacity(
                            order,
                            quotas,
                            0,
                            new EnqueuedArtifactWork(0, 0, 0, 0, 0)
                    ).flatMap(enqueued -> reclaimUnusedCapacity(
                            order,
                            enqueued,
                            limit,
                            0
                    ));
                })
                .map(EnqueuedArtifactWork::toSyncResult);
    }

    private Mono<EnqueuedArtifactWork> enqueueReservedCapacity(
            List<WorkType> order,
            ArtifactWorkQuotas quotas,
            int index,
            EnqueuedArtifactWork enqueued
    ) {
        if (index >= order.size()) {
            return Mono.just(enqueued);
        }
        WorkType workType = order.get(index);
        return enqueueArtifactWork(workType, quotas.forType(workType))
                .flatMap(inserted -> enqueueReservedCapacity(
                        order,
                        quotas,
                        index + 1,
                        enqueued.plus(workType, inserted)
                ));
    }

    private Mono<EnqueuedArtifactWork> reclaimUnusedCapacity(
            List<WorkType> order,
            EnqueuedArtifactWork enqueued,
            int limit,
            int index
    ) {
        int remaining = limit - enqueued.total();
        if (remaining <= 0 || index >= order.size()) {
            return Mono.just(enqueued);
        }
        WorkType workType = order.get(index);
        return enqueueArtifactWork(workType, remaining)
                .flatMap(inserted -> reclaimUnusedCapacity(
                        order,
                        enqueued.plus(workType, inserted),
                        limit,
                        index + 1
                ));
    }

    private Mono<Integer> enqueueArtifactWork(WorkType workType, int limit) {
        return switch (workType) {
            case DRAFT_SOURCE -> enqueueDraftWork(limit);
            case TERMINAL_SOURCE -> enqueueTerminalWork(limit);
            case EXPORT_ARTIFACT -> enqueueExportArtifactWork(limit);
            case SEMANTIC_BATCH_INPUT -> enqueueSemanticArtifactWork(
                    workType,
                    "BATCH_INPUT",
                    limit
            );
            case SEMANTIC_STAGE_RESULT -> enqueueSemanticArtifactWork(
                    workType,
                    "STAGE_RESULT",
                    limit
            );
            case RUN_METADATA, EXPORT_METADATA -> Mono.error(
                    new IllegalArgumentException(
                            "Metadata work has a separate retention owner"
                    )
            );
        };
    }

    private static List<WorkType> rotatedArtifactTypes(int startOffset) {
        List<WorkType> resources = List.of(
                WorkType.DRAFT_SOURCE,
                WorkType.TERMINAL_SOURCE,
                WorkType.EXPORT_ARTIFACT,
                WorkType.SEMANTIC_BATCH_INPUT,
                WorkType.SEMANTIC_STAGE_RESULT
        );
        if (startOffset < 0 || startOffset >= resources.size()) {
            throw new IllegalStateException(
                    "Retention fairness offset is outside its DB range"
            );
        }
        List<WorkType> rotated = new ArrayList<>(resources.size());
        for (int index = 0; index < resources.size(); index++) {
            rotated.add(resources.get(
                    (startOffset + index) % resources.size()
            ));
        }
        return List.copyOf(rotated);
    }

    private static ArtifactWorkQuotas artifactWorkQuotas(
            int limit,
            List<WorkType> order
    ) {
        int sharedQuota = limit / order.size();
        int remainder = limit % order.size();
        ArtifactWorkQuotas quotas = new ArtifactWorkQuotas(
                sharedQuota,
                sharedQuota,
                sharedQuota,
                sharedQuota,
                sharedQuota
        );
        for (int index = 0; index < remainder; index++) {
            quotas = quotas.plus(order.get(index), 1);
        }
        return quotas;
    }

    private Mono<Integer> enqueueDraftWork(int limit) {
        return enqueueRunWork(
                WorkType.DRAFT_SOURCE,
                """
                r.started_at IS NULL
                AND r.status IN ('UPLOADED', 'CANCELLED')
                AND r.source_state IN ('AVAILABLE', 'EXPIRED')
                AND r.draft_expires_at IS NOT NULL
                AND r.draft_expires_at <= clock_timestamp()
                """,
                "r.draft_expires_at",
                limit
        );
    }

    private Mono<Integer> enqueueTerminalWork(int limit) {
        return enqueueRunWork(
                WorkType.TERMINAL_SOURCE,
                """
                r.started_at IS NOT NULL
                AND r.status IN ('COMPLETED', 'FAILED', 'CANCELLED')
                AND r.source_state IN ('AVAILABLE', 'EXPIRED')
                AND r.source_expires_at IS NOT NULL
                AND r.source_expires_at <= clock_timestamp()
                """,
                "r.source_expires_at",
                limit
        );
    }

    private Mono<Integer> enqueueExportArtifactWork(int limit) {
        return enqueueExportWork(
                WorkType.EXPORT_ARTIFACT,
                """
                e.status IN ('COMPLETED', 'EXPIRED')
                AND e.artifact_locator IS NOT NULL
                AND e.expires_at IS NOT NULL
                AND e.expires_at <= clock_timestamp()
                """,
                "e.expires_at",
                limit
        );
    }

    private Mono<Integer> enqueueSemanticArtifactWork(
            WorkType workType,
            String artifactKind,
            int limit
    ) {
        if (limit <= 0) {
            return Mono.just(0);
        }
        return database.sql("""
                        WITH candidates AS (
                            SELECT manifest.artifact_id,
                                   manifest.project_id,
                                   manifest.run_id
                              FROM push_semantic_artifact_manifests manifest
                              JOIN push_evaluation_runs run
                                ON run.id = manifest.run_id
                               AND run.project_id = manifest.project_id
                             WHERE manifest.artifact_kind = :artifactKind
                               AND manifest.lifecycle_status <> 'DELETED'
                               AND (
                                   manifest.lifecycle_status IN (
                                       'EXPIRED', 'DELETE_PENDING',
                                       'ORPHAN_FENCED'
                                   )
                                   OR (
                                       manifest.lifecycle_status = 'RESERVED'
                                       AND manifest.write_lease_expires_at
                                           <= clock_timestamp()
                                   )
                                   OR (
                                       manifest.lifecycle_status = 'AVAILABLE'
                                       AND (
                                           manifest.retention_deadline
                                               <= clock_timestamp()
                                           OR run.deleted_at IS NOT NULL
                                           OR run.source_state = 'DELETED'
                                       )
                                   )
                               )
                               AND NOT EXISTS (
                                   SELECT 1
                                     FROM push_retention_work existing
                                    WHERE existing.policy_version =
                                              :policyVersion
                                      AND existing.work_type = :workType
                                      AND existing.resource_id =
                                          manifest.artifact_id
                               )
                             ORDER BY CASE manifest.lifecycle_status
                                          WHEN 'DELETE_PENDING' THEN 0
                                          WHEN 'ORPHAN_FENCED' THEN 1
                                          WHEN 'EXPIRED' THEN 2
                                          WHEN 'RESERVED' THEN 3
                                          ELSE 4
                                      END,
                                      COALESCE(
                                          manifest.write_lease_expires_at,
                                          manifest.retention_deadline
                                      ),
                                      manifest.artifact_id
                             FOR UPDATE OF manifest SKIP LOCKED
                             LIMIT :limit
                        )
                        INSERT INTO push_retention_work (
                            id, policy_version, work_type, project_id,
                            resource_id, run_id, status, phase
                        )
                        SELECT gen_random_uuid(), :policyVersion, :workType,
                               candidate.project_id, candidate.artifact_id,
                               candidate.run_id, 'PENDING', 'DISCOVERED'
                          FROM candidates candidate
                        ON CONFLICT (
                            policy_version, work_type, resource_id
                        ) DO NOTHING
                        """)
                .bind("artifactKind", artifactKind)
                .bind("policyVersion", POLICY_VERSION)
                .bind("workType", workType.name())
                .bind("limit", limit)
                .fetch()
                .rowsUpdated()
                .map(Math::toIntExact);
    }

    private Mono<Integer> enqueueRunWork(
            WorkType workType,
            String duePredicate,
            String dueColumn,
            int limit
    ) {
        if (limit <= 0) {
            return Mono.just(0);
        }
        String sql = """
                WITH candidates AS (
                    SELECT r.id, r.project_id
                      FROM push_evaluation_runs r
                     WHERE %s
                       AND NOT EXISTS (
                           SELECT 1
                             FROM push_retention_work existing
                            WHERE existing.policy_version = :policyVersion
                              AND existing.work_type = :workType
                              AND existing.resource_id = r.id
                       )
                     ORDER BY %s, r.id
                     FOR UPDATE SKIP LOCKED
                     LIMIT :limit
                )
                INSERT INTO push_retention_work (
                    id, policy_version, work_type, project_id,
                    resource_id, run_id, status, phase
                )
                SELECT gen_random_uuid(), :policyVersion, :workType, c.project_id,
                       c.id, c.id, 'PENDING', 'DISCOVERED'
                  FROM candidates c
                ON CONFLICT (policy_version, work_type, resource_id) DO NOTHING
                """.formatted(duePredicate, dueColumn);
        return database.sql(sql)
                .bind("policyVersion", POLICY_VERSION)
                .bind("workType", workType.name())
                .bind("limit", limit)
                .fetch()
                .rowsUpdated()
                .map(Math::toIntExact);
    }

    private Mono<Integer> enqueueExportWork(
            WorkType workType,
            String duePredicate,
            String dueColumn,
            int limit
    ) {
        if (limit <= 0) {
            return Mono.just(0);
        }
        String sql = """
                WITH candidates AS (
                    SELECT e.id, e.project_id, e.run_id
                      FROM push_evaluation_exports e
                     WHERE %s
                       AND NOT EXISTS (
                           SELECT 1
                             FROM push_retention_work existing
                            WHERE existing.policy_version = :policyVersion
                              AND existing.work_type = :workType
                              AND existing.resource_id = e.id
                       )
                     ORDER BY %s, e.id
                     FOR UPDATE SKIP LOCKED
                     LIMIT :limit
                )
                INSERT INTO push_retention_work (
                    id, policy_version, work_type, project_id,
                    resource_id, run_id, export_id, status, phase
                )
                SELECT gen_random_uuid(), :policyVersion, :workType, c.project_id,
                       c.id, c.run_id, c.id, 'PENDING', 'DISCOVERED'
                  FROM candidates c
                ON CONFLICT (policy_version, work_type, resource_id) DO NOTHING
                """.formatted(duePredicate, dueColumn);
        return database.sql(sql)
                .bind("policyVersion", POLICY_VERSION)
                .bind("workType", workType.name())
                .bind("limit", limit)
                .fetch()
                .rowsUpdated()
                .map(Math::toIntExact);
    }

    private Mono<LockedWork> lockWork(ClaimedWork work) {
        return database.sql("""
                        SELECT status, phase, cursor
                          FROM push_retention_work
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND policy_version = :policyVersion
                           AND work_type = :workType
                           AND (
                               (
                                   status = 'CLAIMED'
                                   AND lease_owner = :leaseOwner
                                   AND lease_token = :leaseToken
                                   AND lease_expires_at > clock_timestamp()
                               )
                               OR (
                                   status = 'COMPLETED'
                                   AND completion_token = :leaseToken
                               )
                           )
                         FOR UPDATE
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("policyVersion", work.policyVersion())
                .bind("workType", work.workType().name())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .map((row, metadata) -> new LockedWork(
                        WorkStatus.valueOf(row.get("status", String.class)),
                        WorkPhase.valueOf(row.get("phase", String.class)),
                        longNumber(row.get("cursor"))
                ))
                .one();
    }

    private Mono<LockedRun> lockRun(ClaimedWork work) {
        return database.sql("""
                        SELECT status, started_at, source_state, failure_code,
                               draft_expires_at, source_expires_at,
                               draft_expires_at IS NOT NULL
                                   AND draft_expires_at <= clock_timestamp()
                                   AS draft_due,
                               source_expires_at IS NOT NULL
                                   AND source_expires_at <= clock_timestamp()
                                   AS source_due
                          FROM push_evaluation_runs
                         WHERE project_id = :projectId
                           AND id = :runId
                         FOR UPDATE
                        """)
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .map((row, metadata) -> new LockedRun(
                        row.get("status", String.class),
                        nullableInstant(row.get("started_at")),
                        row.get("source_state", String.class),
                        row.get("failure_code", String.class),
                        nullableInstant(row.get("draft_expires_at")),
                        nullableInstant(row.get("source_expires_at")),
                        Boolean.TRUE.equals(row.get("draft_due", Boolean.class)),
                        Boolean.TRUE.equals(row.get("source_due", Boolean.class))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality retention run disappeared"
                )));
    }

    private boolean validateSourceExpiry(ClaimedWork work, LockedRun run) {
        if (work.workType() == WorkType.DRAFT_SOURCE) {
            return "CANCELLED".equals(run.status())
                    && run.startedAt() == null
                    && run.draftDue()
                    && ("AVAILABLE".equals(run.sourceState())
                        || "EXPIRED".equals(run.sourceState())
                        || "DELETED".equals(run.sourceState()));
        }
        return run.startedAt() != null
                && terminal(run.status())
                && run.sourceDue()
                && ("AVAILABLE".equals(run.sourceState())
                    || "EXPIRED".equals(run.sourceState())
                    || "DELETED".equals(run.sourceState()));
    }

    private Mono<Boolean> expireRunAndChildren(ClaimedWork work) {
        Mono<Long> expireRun = database.sql("""
                        UPDATE push_evaluation_runs
                           SET source_state = CASE
                                   WHEN source_state = 'AVAILABLE' THEN 'EXPIRED'
                                   ELSE source_state
                               END,
                               preflight_summary_json =
                                   preflight_summary_json - 'previewRows',
                               updated_at = GREATEST(updated_at, clock_timestamp()),
                               version = CASE
                                   WHEN source_state = 'AVAILABLE'
                                       OR preflight_summary_json
                                           <> preflight_summary_json - 'previewRows'
                                       THEN version + 1
                                   ELSE version
                               END
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND source_state IN ('AVAILABLE', 'EXPIRED', 'DELETED')
                        """)
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .fetch()
                .rowsUpdated();
        Mono<Long> expireRows = work.workType() == WorkType.DRAFT_SOURCE
                ? Mono.just(0L)
                : database.sql("""
                                UPDATE push_evaluation_rows
                                   SET source_state = CASE
                                           WHEN source_state = 'AVAILABLE' THEN 'EXPIRED'
                                           ELSE source_state
                                       END,
                                       content_visibility = CASE
                                           WHEN content_visibility = 'AVAILABLE'
                                               THEN 'EXPIRED'
                                           ELSE content_visibility
                                       END,
                                       updated_at = GREATEST(
                                           updated_at,
                                           clock_timestamp()
                                       ),
                                       row_version = CASE
                                           WHEN source_state = 'AVAILABLE'
                                               OR content_visibility = 'AVAILABLE'
                                               THEN row_version + 1
                                           ELSE row_version
                                       END
                                 WHERE project_id = :projectId
                                   AND run_id = :runId
                                """)
                        .bind("projectId", work.projectId())
                        .bind("runId", work.runId())
                        .fetch()
                        .rowsUpdated();
        Mono<Long> expireRevisions = work.workType() == WorkType.DRAFT_SOURCE
                ? Mono.just(0L)
                : database.sql("""
                                UPDATE push_content_revisions revision
                                   SET content_visibility = 'EXPIRED'
                                 WHERE revision.project_id = :projectId
                                   AND revision.content_visibility = 'AVAILABLE'
                                   AND (
                                       EXISTS (
                                           SELECT 1
                                             FROM push_row_evaluations evaluation
                                            WHERE evaluation.project_id = :projectId
                                              AND evaluation.source_run_id = :runId
                                              AND evaluation.content_revision_id =
                                                  revision.id
                                       )
                                       OR EXISTS (
                                           SELECT 1
                                             FROM push_evaluation_rows evaluation_row
                                            WHERE evaluation_row.project_id = :projectId
                                              AND evaluation_row.run_id = :runId
                                              AND evaluation_row.origin_row_id =
                                                  revision.origin_row_id
                                              AND evaluation_row.content_hash =
                                                  revision.content_hash
                                       )
                                   )
                                """)
                        .bind("projectId", work.projectId())
                        .bind("runId", work.runId())
                        .fetch()
                        .rowsUpdated();
        return expireRun
                .flatMap(updated -> updated == 1
                        ? expireRows.then(expireRevisions)
                        : Mono.error(new IllegalStateException(
                                "Push Quality source expiry lost its run lock"
                        )))
                .then(purgeSemanticClusteringSourceData(work))
                .then(database.sql("""
                                UPDATE push_retention_work
                                   SET phase = 'SOURCE_EXPIRED',
                                       updated_at = clock_timestamp()
                                 WHERE id = :workId
                                   AND project_id = :projectId
                                   AND resource_id = :resourceId
                                   AND status = 'CLAIMED'
                                   AND lease_owner = :leaseOwner
                                   AND lease_token = :leaseToken
                                   AND lease_expires_at > clock_timestamp()
                                   AND phase IN ('DISCOVERED', 'SOURCE_EXPIRED')
                                """)
                        .bind("workId", work.id())
                        .bind("projectId", work.projectId())
                        .bind("resourceId", work.resourceId())
                        .bind("leaseOwner", work.leaseOwner())
                        .bind("leaseToken", work.leaseToken())
                        .fetch()
                        .rowsUpdated())
                .flatMap(updated -> updated == 1
                        ? Mono.just(true)
                        : Mono.error(new RetentionFenceLostException(
                                "Push Quality source expiry lost its lease"
                        )));
    }

    private Mono<Void> purgeSemanticClusteringSourceData(ClaimedWork work) {
        return database.sql("""
                        SELECT cleared_row_projections,
                               purged_memberships,
                               purged_embeddings,
                               purged_receipts
                          FROM purge_push_semantic_clustering_source_data(
                              :workId,
                              :projectId,
                              :runId,
                              :leaseOwner,
                              :leaseToken
                          )
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .map((row, metadata) -> new SemanticRetentionPurge(
                        longNumber(row.get("cleared_row_projections")),
                        longNumber(row.get("purged_memberships")),
                        longNumber(row.get("purged_embeddings")),
                        longNumber(row.get("purged_receipts"))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Semantic clustering retention returned no receipt"
                )))
                .flatMap(purge -> purge.valid()
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Semantic clustering retention receipt is invalid"
                        )));
    }

    private Mono<Boolean> liveClaim(ClaimedWork work) {
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM push_retention_work
                             WHERE id = :workId
                               AND project_id = :projectId
                               AND resource_id = :resourceId
                               AND status = 'CLAIMED'
                               AND lease_owner = :leaseOwner
                               AND lease_token = :leaseToken
                               AND lease_expires_at > clock_timestamp()
                        ) AS live
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .map((row, metadata) -> Boolean.TRUE.equals(
                        row.get("live", Boolean.class)
                ))
                .one();
    }

    private Mono<Boolean> markSourceExpired(ClaimedWork work) {
        return database.sql("""
                        UPDATE push_retention_work
                           SET phase = 'SOURCE_EXPIRED',
                               updated_at = clock_timestamp()
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND phase IN ('DISCOVERED', 'SOURCE_EXPIRED')
                        """)
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.just(true)
                        : Mono.error(new RetentionFenceLostException(
                                "Push Quality resource expiry lost its lease"
                        )));
    }

    private Mono<Void> expireExport(ClaimedWork work) {
        return database.sql("""
                        SELECT status,
                               expires_at IS NOT NULL
                                   AND expires_at <= clock_timestamp() AS due
                          FROM push_evaluation_exports
                         WHERE project_id = :projectId
                           AND id = :exportId
                           AND run_id = :runId
                         FOR UPDATE
                        """)
                .bind("projectId", work.projectId())
                .bind("exportId", work.exportId())
                .bind("runId", work.runId())
                .map((row, metadata) -> new LockedExport(
                        row.get("status", String.class),
                        Boolean.TRUE.equals(row.get("due", Boolean.class))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality retention export disappeared"
                )))
                .flatMap(export -> {
                    if (!export.due()
                            || (!"COMPLETED".equals(export.status())
                                && !"EXPIRED".equals(export.status()))) {
                        return Mono.error(new IllegalStateException(
                                "Push Quality export is not eligible for expiry"
                        ));
                    }
                    if ("EXPIRED".equals(export.status())) {
                        return Mono.empty();
                    }
                    return database.sql("""
                                    UPDATE push_evaluation_exports
                                       SET status = 'EXPIRED',
                                           updated_at = clock_timestamp()
                                     WHERE project_id = :projectId
                                       AND id = :exportId
                                       AND run_id = :runId
                                       AND status = 'COMPLETED'
                                    """)
                            .bind("projectId", work.projectId())
                            .bind("exportId", work.exportId())
                            .bind("runId", work.runId())
                            .fetch()
                            .rowsUpdated()
                            .flatMap(updated -> updated == 1
                                    ? Mono.empty()
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality export expiry was fenced"
                                    )));
                });
    }

    private Mono<Void> clearExpiredExportLocator(ClaimedWork work) {
        return database.sql("""
                        SELECT status, artifact_locator
                          FROM push_evaluation_exports
                         WHERE project_id = :projectId
                           AND id = :exportId
                           AND run_id = :runId
                         FOR UPDATE
                        """)
                .bind("projectId", work.projectId())
                .bind("exportId", work.exportId())
                .bind("runId", work.runId())
                .map((row, metadata) -> new ExportDeletionState(
                        row.get("status", String.class),
                        row.get("artifact_locator", String.class)
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality retention export disappeared"
                )))
                .flatMap(export -> {
                    if (!"EXPIRED".equals(export.status())) {
                        return Mono.error(new IllegalStateException(
                                "Push Quality export was not logically expired"
                        ));
                    }
                    if (export.artifactLocator() == null) {
                        return Mono.empty();
                    }
                    return database.sql("""
                                    UPDATE push_evaluation_exports
                                       SET artifact_locator = NULL,
                                           updated_at = clock_timestamp()
                                     WHERE project_id = :projectId
                                       AND id = :exportId
                                       AND run_id = :runId
                                       AND status = 'EXPIRED'
                                       AND artifact_locator IS NOT NULL
                                    """)
                            .bind("projectId", work.projectId())
                            .bind("exportId", work.exportId())
                            .bind("runId", work.runId())
                            .fetch()
                            .rowsUpdated()
                            .flatMap(updated -> updated == 1
                                    ? Mono.empty()
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality export cleanup was fenced"
                                    )));
                });
    }

    private boolean sourceCanBeDeleted(ClaimedWork work, LockedRun run) {
        boolean expired = "EXPIRED".equals(run.sourceState())
                || "DELETED".equals(run.sourceState());
        if (work.workType() == WorkType.DRAFT_SOURCE) {
            return expired
                    && run.startedAt() == null
                    && "CANCELLED".equals(run.status())
                    && run.draftDue();
        }
        return expired
                && run.startedAt() != null
                && terminal(run.status())
                && run.sourceDue();
    }

    private Mono<Void> deleteRunVisibility(ClaimedWork work) {
        Mono<Long> deleteRun = database.sql("""
                        UPDATE push_evaluation_runs
                           SET source_state = 'DELETED',
                               source_artifact_uri = NULL,
                               updated_at = GREATEST(updated_at, clock_timestamp()),
                               version = CASE
                                   WHEN source_state = 'EXPIRED'
                                       OR source_artifact_uri IS NOT NULL
                                       THEN version + 1
                                   ELSE version
                               END
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND source_state IN ('EXPIRED', 'DELETED')
                        """)
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .fetch()
                .rowsUpdated();
        Mono<Long> deleteRows = database.sql("""
                        UPDATE push_evaluation_rows
                           SET source_state = CASE
                                   WHEN source_state = 'EXPIRED' THEN 'DELETED'
                                   ELSE source_state
                               END,
                               content_visibility = CASE
                                   WHEN content_visibility = 'EXPIRED' THEN 'DELETED'
                                   ELSE content_visibility
                               END,
                               updated_at = GREATEST(updated_at, clock_timestamp()),
                               row_version = CASE
                                   WHEN source_state = 'EXPIRED'
                                       OR content_visibility = 'EXPIRED'
                                       THEN row_version + 1
                                   ELSE row_version
                               END
                         WHERE project_id = :projectId
                           AND run_id = :runId
                        """)
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .fetch()
                .rowsUpdated();
        Mono<Long> deleteRevisions = database.sql("""
                        UPDATE push_content_revisions revision
                           SET content_visibility = 'DELETED'
                         WHERE revision.project_id = :projectId
                           AND revision.content_visibility = 'EXPIRED'
                           AND (
                               EXISTS (
                                   SELECT 1
                                     FROM push_row_evaluations evaluation
                                    WHERE evaluation.project_id = :projectId
                                      AND evaluation.source_run_id = :runId
                                      AND evaluation.content_revision_id =
                                          revision.id
                               )
                               OR EXISTS (
                                   SELECT 1
                                     FROM push_evaluation_rows evaluation_row
                                    WHERE evaluation_row.project_id = :projectId
                                      AND evaluation_row.run_id = :runId
                                      AND evaluation_row.origin_row_id =
                                          revision.origin_row_id
                                      AND evaluation_row.content_hash =
                                          revision.content_hash
                               )
                           )
                        """)
                .bind("projectId", work.projectId())
                .bind("runId", work.runId())
                .fetch()
                .rowsUpdated();
        return deleteRun
                .flatMap(updated -> updated == 1
                        ? deleteRows.then(deleteRevisions)
                        : Mono.error(new IllegalStateException(
                                "Push Quality source deletion lost its run lock"
                        )))
                .then();
    }

    private Mono<Boolean> completeClaim(ClaimedWork work, WorkPhase finalPhase) {
        return database.sql("""
                        UPDATE push_retention_work
                           SET status = 'COMPLETED',
                               phase = :finalPhase,
                               completion_token = lease_token,
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               failure_code = NULL,
                               completed_at = clock_timestamp(),
                               updated_at = clock_timestamp()
                         WHERE id = :workId
                           AND project_id = :projectId
                           AND resource_id = :resourceId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("finalPhase", finalPhase.name())
                .bind("workId", work.id())
                .bind("projectId", work.projectId())
                .bind("resourceId", work.resourceId())
                .bind("leaseOwner", work.leaseOwner())
                .bind("leaseToken", work.leaseToken())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.just(true)
                        : Mono.error(new RetentionFenceLostException(
                                "Push Quality retention completion lost its lease"
                        )));
    }

    private static NormalizedRowPage rowPage(
            List<RowCoordinate> rows,
            long afterRowNumber,
            int limit
    ) {
        boolean hasMore = rows.size() > limit;
        int included = Math.min(rows.size(), limit);
        List<UUID> rowIds = new ArrayList<>(included);
        long nextCursor = afterRowNumber;
        for (int index = 0; index < included; index++) {
            RowCoordinate row = rows.get(index);
            rowIds.add(row.rowId());
            nextCursor = row.rowNumber();
        }
        return new NormalizedRowPage(rowIds, nextCursor, hasMore);
    }

    private static ClaimedWork mapClaim(Row row) {
        return new ClaimedWork(
                row.get("id", UUID.class),
                row.get("policy_version", String.class),
                WorkType.valueOf(row.get("work_type", String.class)),
                row.get("project_id", UUID.class),
                row.get("resource_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("export_id", UUID.class),
                WorkPhase.valueOf(row.get("phase", String.class)),
                longNumber(row.get("cursor")),
                number(row.get("attempt_count")),
                row.get("lease_owner", String.class),
                row.get("lease_token", UUID.class),
                instant(row.get("lease_expires_at"))
        );
    }

    private static boolean completionPhase(WorkType type, WorkPhase phase) {
        return switch (type) {
            case DRAFT_SOURCE, TERMINAL_SOURCE, EXPORT_ARTIFACT,
                    SEMANTIC_BATCH_INPUT, SEMANTIC_STAGE_RESULT ->
                    phase == WorkPhase.RESOURCE_DELETED;
            case RUN_METADATA, EXPORT_METADATA ->
                    phase == WorkPhase.METADATA_PURGED;
        };
    }

    private static boolean terminal(String status) {
        return "COMPLETED".equals(status)
                || "FAILED".equals(status)
                || "CANCELLED".equals(status);
    }

    private static void requireSourceWork(ClaimedWork work) {
        Objects.requireNonNull(work, "work");
        if (work.workType() != WorkType.DRAFT_SOURCE
                && work.workType() != WorkType.TERMINAL_SOURCE) {
            throw new IllegalArgumentException(
                    "Retention work does not address a run source"
            );
        }
    }

    private static int batchLimit(int limit) {
        if (limit < 1 || limit > MAX_BATCH) {
            throw new IllegalArgumentException(
                    "Retention limit must be between 1 and 500"
            );
        }
        return limit;
    }

    private static int leaseSeconds(Duration duration) {
        Objects.requireNonNull(duration, "leaseDuration");
        long seconds = duration.toSeconds();
        if (seconds < MIN_LEASE_SECONDS || seconds > MAX_LEASE_SECONDS) {
            throw new IllegalArgumentException(
                    "Retention lease must be between 5 seconds and 5 minutes"
            );
        }
        return Math.toIntExact(seconds);
    }

    private static int delaySeconds(Duration duration) {
        Objects.requireNonNull(duration, "delay");
        long seconds = duration.toSeconds();
        if (seconds < 1 || seconds > 3_600) {
            throw new IllegalArgumentException(
                    "Retention retry delay must be between 1 second and 1 hour"
            );
        }
        return Math.toIntExact(seconds);
    }

    private static String leaseOwner(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 160) {
            throw new IllegalArgumentException(
                    "Retention leaseOwner is required and bounded"
            );
        }
        return value.trim();
    }

    private static String failureCode(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("failureCode is required");
        }
        String code = value.trim().toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(
                    "failureCode must be a bounded reason code"
            );
        }
        return code;
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(
                "Required Push Quality retention number is missing"
        );
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(
                "Required Push Quality retention cursor is missing"
        );
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : instant(value);
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException(
                "Required Push Quality retention timestamp is missing"
        );
    }

    private record RowCoordinate(UUID rowId, int rowNumber) {
    }

    private record EnqueuedArtifactWork(
            int drafts,
            int terminalSources,
            int exportArtifacts,
            int semanticBatchInputs,
            int semanticStageResults
    ) {

        private int total() {
            return drafts
                    + terminalSources
                    + exportArtifacts
                    + semanticBatchInputs
                    + semanticStageResults;
        }

        private EnqueuedArtifactWork plus(WorkType workType, int added) {
            return switch (workType) {
                case DRAFT_SOURCE -> new EnqueuedArtifactWork(
                        drafts + added,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case TERMINAL_SOURCE -> new EnqueuedArtifactWork(
                        drafts,
                        terminalSources + added,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case EXPORT_ARTIFACT -> new EnqueuedArtifactWork(
                        drafts,
                        terminalSources,
                        exportArtifacts + added,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case SEMANTIC_BATCH_INPUT -> new EnqueuedArtifactWork(
                        drafts,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs + added,
                        semanticStageResults
                );
                case SEMANTIC_STAGE_RESULT -> new EnqueuedArtifactWork(
                        drafts,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults + added
                );
                case RUN_METADATA, EXPORT_METADATA ->
                        throw new IllegalArgumentException(
                                "Metadata work is not artifact work"
                        );
            };
        }

        private SyncResult toSyncResult() {
            return new SyncResult(
                    drafts,
                    terminalSources,
                    exportArtifacts,
                    semanticBatchInputs,
                    semanticStageResults,
                    0,
                    0
            );
        }
    }

    private record ArtifactWorkQuotas(
            int drafts,
            int terminalSources,
            int exportArtifacts,
            int semanticBatchInputs,
            int semanticStageResults
    ) {

        private int forType(WorkType workType) {
            return switch (workType) {
                case DRAFT_SOURCE -> drafts;
                case TERMINAL_SOURCE -> terminalSources;
                case EXPORT_ARTIFACT -> exportArtifacts;
                case SEMANTIC_BATCH_INPUT -> semanticBatchInputs;
                case SEMANTIC_STAGE_RESULT -> semanticStageResults;
                case RUN_METADATA, EXPORT_METADATA ->
                        throw new IllegalArgumentException(
                                "Metadata work is not artifact work"
                        );
            };
        }

        private ArtifactWorkQuotas plus(WorkType workType, int added) {
            return switch (workType) {
                case DRAFT_SOURCE -> new ArtifactWorkQuotas(
                        drafts + added,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case TERMINAL_SOURCE -> new ArtifactWorkQuotas(
                        drafts,
                        terminalSources + added,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case EXPORT_ARTIFACT -> new ArtifactWorkQuotas(
                        drafts,
                        terminalSources,
                        exportArtifacts + added,
                        semanticBatchInputs,
                        semanticStageResults
                );
                case SEMANTIC_BATCH_INPUT -> new ArtifactWorkQuotas(
                        drafts,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs + added,
                        semanticStageResults
                );
                case SEMANTIC_STAGE_RESULT -> new ArtifactWorkQuotas(
                        drafts,
                        terminalSources,
                        exportArtifacts,
                        semanticBatchInputs,
                        semanticStageResults + added
                );
                case RUN_METADATA, EXPORT_METADATA ->
                        throw new IllegalArgumentException(
                                "Metadata work is not artifact work"
                        );
            };
        }
    }

    private record LockedWork(
            WorkStatus status,
            WorkPhase phase,
            long cursor
    ) {
    }

    private record LockedRun(
            String status,
            Instant startedAt,
            String sourceState,
            String failureCode,
            Instant draftExpiresAt,
            Instant sourceExpiresAt,
            boolean draftDue,
            boolean sourceDue
    ) {
    }

    private record LockedExport(String status, boolean due) {
    }

    private record ExportDeletionState(
            String status,
            String artifactLocator
    ) {
    }

    private record SemanticRetentionPurge(
            long clearedRowProjections,
            long purgedMemberships,
            long purgedEmbeddings,
            long purgedReceipts
    ) {

        private boolean valid() {
            return clearedRowProjections >= 0
                    && purgedMemberships >= 0
                    && purgedEmbeddings >= 0
                    && purgedReceipts >= 0
                    && purgedReceipts <= 1;
        }
    }

    private static final class RetentionFenceLostException
            extends RuntimeException {

        private RetentionFenceLostException(String message) {
            super(message);
        }
    }
}
