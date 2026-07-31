package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushImprovementPlanAssembler;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.ImprovementPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.PreparedPlan;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ContentRevisionDraft;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CreateCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.RetryCommand;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.RetrySchedule;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcRowReaders;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushStoredPlanFindingRowMapper;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc
        .PushStoredPlanFindingRowMapper.StoredPlanFinding;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.SCORE_DEFINITION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.THRESHOLD_VERSION;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.AuditOutboxWriter;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.CommandLedgerStore;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.CompletionFactWriter;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.LeaseStore;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.ProjectionWriter;
import static com.svedentsov.qa.pushquality.infrastructure.PushRowEvaluationPersistenceStores.ReadStore;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcBinder.timestamp;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcBinder.nullableText;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcBinder.nullableUuid;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc
        .PushQualitySqlPolicy.databaseClockStatement;
import static com.svedentsov.qa.pushquality.infrastructure.r2dbc
        .PushQualitySqlPolicy.liveLeaseStatement;

/**
 * PostgreSQL command ledger and leased work queue for non-release row
 * revisions.
 *
 * <p>Every command is project scoped and serialized by the project lock. A
 * worker is fenced by both the immutable lease token and the monotonically
 * increasing job version. Heartbeat updates may advance the stored version,
 * so terminal writes accept only versions at or above the claim generation
 * while still requiring the exact live lease token.</p>
 */
final class PostgresPushRowEvaluationPersistence implements
        CommandLedgerStore,
        LeaseStore,
        CompletionFactWriter,
        ProjectionWriter,
        ReadStore {

    private static final String AGENT_NAME =
            "push-message-semantic-evaluator";
    private static final String PERMISSION =
            "PUSHQUALITY_SEMANTIC_EVALUATE";
    private static final String READ_SCOPES =
            "[\"PUSHQUALITY_SEMANTIC_BATCH_READ\"]";
    private static final String WRITE_SCOPES =
            "[\"PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE\"]";
    private static final String INCOMPLETE_IMPROVEMENT_PLAN = """
            {
              "status": "NOT_AVAILABLE",
              "reasonCode": "SEMANTIC_EVALUATION_INCOMPLETE",
              "summary": null,
              "orderedFindingIds": [],
              "generatedRewriteAvailable": false,
              "definitionVersion": "push-remediation-v1"
            }
            """;

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec jsonCodec;
    private final PushR2dbcRowReaders rowReaders;
    private final PushStoredPlanFindingRowMapper storedPlanFindings;
    private final PushImprovementPlanAssembler improvementPlans;
    private final AuditOutboxWriter auditOutbox;

    PostgresPushRowEvaluationPersistence(
            DatabaseClient database,
            ObjectMapper objectMapper,
            PushImprovementPlanAssembler improvementPlans,
            AuditOutboxWriter auditOutbox
    ) {
        this.database = Objects.requireNonNull(database, "database");
        ObjectMapper requiredObjectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
        this.jsonCodec = new PushR2dbcJsonCodec(requiredObjectMapper);
        this.rowReaders = new PushR2dbcRowReaders(jsonCodec);
        this.storedPlanFindings = new PushStoredPlanFindingRowMapper(
                rowReaders
        );
        this.improvementPlans = Objects.requireNonNull(
                improvementPlans,
                "improvementPlans"
        );
        this.auditOutbox = Objects.requireNonNull(
                auditOutbox,
                "auditOutbox"
        );
    }

    @Override
    public Mono<Resource> findReplay(ReplayQuery query) {
        Objects.requireNonNull(query, "query");
        return findCommand(query.projectId(), query.idempotencyKeyHash())
                .flatMap(command -> {
                    if (command.commandType() != CommandType.CREATE
                            || !command.sourceRunId().equals(
                            query.sourceRunId())
                            || !command.sourceRowId().equals(
                            query.sourceRowId())
                             || !command.requestFingerprint().equals(
                             query.requestFingerprint())
                             || command.operationGeneration()
                             != query.operationGeneration()) {
                        return Mono.error(conflict(
                                "IDEMPOTENCY_KEY_REUSED"
                        ));
                    }
                    return Mono.just(command.resource());
                });
    }

    @Override
    public Mono<Resource> create(CreateCommand command) {
        Objects.requireNonNull(command, "command");
        Mono<Resource> work = lockProject(command.projectId())
                .flatMap(ignored -> findCommand(
                                command.projectId(),
                                command.idempotencyKeyHash()
                        )
                        .flatMap(existing ->
                                replayCreate(existing, command))
                        .switchIfEmpty(Mono.defer(() ->
                                createLocked(command))));
        return work;
    }

    @Override
    public Mono<Resource> retry(RetryCommand command) {
        Objects.requireNonNull(command, "command");
        Mono<Resource> work = lockProject(command.projectId())
                .flatMap(ignored -> findCommand(
                                command.projectId(),
                                command.idempotencyKeyHash()
                        )
                        .flatMap(existing ->
                                replayRetry(existing, command))
                        .switchIfEmpty(Mono.defer(() ->
                                retryLocked(command))));
        return work;
    }

    @Override
    public Mono<ClaimedJob> claimNext(
            String leaseOwner,
            Instant claimedAt,
            Duration leaseDuration
    ) {
        String owner = bounded(leaseOwner, "leaseOwner", 200);
        Objects.requireNonNull(claimedAt, "claimedAt");
        long leaseSeconds = leaseSeconds(leaseDuration);
        Mono<ClaimedJob> work = databaseNow()
                .flatMap(now -> lockNextWork(now)
                        .flatMap(locked -> promoteRetryWait(
                                        locked,
                                        now
                                )
                                .flatMap(ready -> claimLocked(
                                        ready,
                                        owner,
                                        now,
                                        now.plusSeconds(leaseSeconds)
                                ))));
        return work;
    }

    @Override
    public Mono<Boolean> renewLease(
            ClaimedJob job,
            Instant renewedAt,
            Duration leaseDuration
    ) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(renewedAt, "renewedAt");
        long leaseSeconds = leaseSeconds(leaseDuration);
        return database.sql(liveLeaseStatement("""
                        WITH db_time AS MATERIALIZED (
                            SELECT clock_timestamp() AS renewed_at
                        )
                        UPDATE push_row_evaluation_jobs
                           SET lease_expires_at = GREATEST(
                                   lease_expires_at,
                                   db_time.renewed_at
                                       + (:leaseSeconds
                                           * interval '1 second')
                               ),
                               updated_at = GREATEST(
                                   updated_at,
                                   db_time.renewed_at
                               ),
                               version = version + 1
                          FROM db_time
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'RUNNING'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > db_time.renewed_at
                           AND version >= :claimVersion
                        """))
                .bind("leaseSeconds", leaseSeconds)
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("claimVersion", job.jobVersion())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> complete(
            ClaimedJob job,
            Completion completion
    ) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(completion, "completion");
        validateCompletion(job, completion);
        PersistedRowEvaluation evaluation = completion.evaluation();
        PreparedPlan deterministicRemediation = improvementPlans.assemble(
                evaluation.rowEvaluationId(),
                evaluation.findings(),
                Locale.forLanguageTag("ru")
        );
        Mono<Boolean> work = lockFencedJob(job)
                .flatMap(lockedJob -> lockFencedEvaluation(job)
                        .flatMap(lockedEvaluation ->
                                insertCompletionFacts(
                                        job,
                                        completion,
                                        deterministicRemediation
                                )
                                        .then(loadCompletionImprovementPlan(
                                                job,
                                                completion
                                        ))
                                        .flatMap(improvementPlan ->
                                                completeAttempt(
                                                        job,
                                                        completion
                                                ).then(completeEvaluation(
                                                        job,
                                                        completion,
                                                        improvementPlan,
                                                        lockedEvaluation
                                                                .version()
                                                )))
                                        .then(completeJob(
                                                job,
                                                completion.completedAt(),
                                                lockedJob.version()
                                        ))
                                        .then(advanceRouteRow(
                                                job,
                                                completion.completedAt()
                                        ))
                                        .then(auditOutbox.completed(
                                                job,
                                                completion,
                                                lockedJob.humanInitiatorId(),
                                                lockedEvaluation
                                                        .evaluationMode(),
                                                lockedEvaluation.status()
                                        ))
                                        .thenReturn(true)))
                .defaultIfEmpty(false);
        return work;
    }

    @Override
    public Mono<Boolean> scheduleRetry(
            ClaimedJob job,
            RetrySchedule schedule
    ) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(schedule, "schedule");
        long delaySeconds = retryDelaySeconds(schedule.delay());
        Mono<Boolean> work = databaseNow()
                .flatMap(now -> lockFencedJob(job)
                        .flatMap(lockedJob ->
                                lockFencedEvaluation(job)
                                        .flatMap(lockedEvaluation ->
                                                retryAttempt(
                                                        job,
                                                        schedule.failureCode(),
                                                        now
                                                )
                                                        .then(markEvaluationRetryWait(
                                                                job,
                                                                schedule.failureCode(),
                                                                lockedEvaluation.version()
                                                        ))
                                                        .then(insertQueuedAttempt(
                                                                job.resource()
                                                                        .rowEvaluationId(),
                                                                job.attemptNumber()
                                                                        + 1,
                                                                "TECHNICAL_RETRY",
                                                                job.resource()
                                                                        .cacheStatus(),
                                                                now
                                                        ))
                                                        .then(markJobRetryWait(
                                                                job,
                                                                schedule.failureCode(),
                                                                now,
                                                                now.plusSeconds(
                                                                        delaySeconds
                                                                ),
                                                                lockedJob.version()
                                                        ))
                                                        .thenReturn(true))))
                .defaultIfEmpty(false);
        return work;
    }

    @Override
    public Mono<Boolean> fail(
            ClaimedJob job,
            String failureCode,
            Instant failedAt
    ) {
        Objects.requireNonNull(job, "job");
        String code = machineCode(failureCode, "failureCode");
        Objects.requireNonNull(failedAt, "failedAt");
        Mono<Boolean> work = databaseNow()
                .flatMap(now -> lockFencedJob(job)
                        .flatMap(lockedJob ->
                                lockFencedEvaluation(job)
                                        .flatMap(lockedEvaluation ->
                                                failAttempt(job, code, now)
                                                        .then(failEvaluation(
                                                                job,
                                                                code,
                                                                now,
                                                                lockedEvaluation.version()
                                                        ))
                                                        .then(failJob(
                                                                job,
                                                                code,
                                                                now,
                                                                lockedJob.version()
                                                        ))
                                                        .then(advanceRouteRow(
                                                                job,
                                                                now
                                                        ))
                                                        .then(auditOutbox
                                                                .failed(
                                                                        job,
                                                                        code,
                                                                        now,
                                                                        lockedJob
                                                                                .humanInitiatorId(),
                                                                        lockedEvaluation
                                                                                .evaluationMode(),
                                                                        lockedEvaluation
                                                                                .status()
                                                                ))
                                                        .thenReturn(true))))
                .defaultIfEmpty(false);
        return work;
    }

    @Override
    public Mono<com.svedentsov.qa.pushquality.application
            .PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return database.sql("""
                        WITH observed AS MATERIALIZED (
                            SELECT clock_timestamp() AS now
                        ), eligible AS (
                            SELECT CASE
                                       WHEN job.status = 'RUNNING'
                                           THEN job.lease_expires_at
                                       ELSE GREATEST(
                                           job.created_at,
                                           job.available_at
                                       )
                                   END AS ready_at
                              FROM push_row_evaluation_jobs job
                              JOIN push_row_evaluations evaluation
                                ON evaluation.id = job.row_evaluation_id
                               AND evaluation.project_id = job.project_id
                               AND evaluation.source_run_id = job.source_run_id
                               AND evaluation.source_row_id = job.source_row_id
                              JOIN push_evaluation_rows route
                                ON route.id = job.source_row_id
                               AND route.project_id = job.project_id
                               AND route.run_id = job.source_run_id
                               AND route.latest_row_evaluation_id =
                                   job.row_evaluation_id
                              JOIN push_content_revisions content
                                ON content.id =
                                   evaluation.content_revision_id
                               AND content.project_id =
                                   evaluation.project_id
                               AND content.origin_row_id =
                                   evaluation.origin_row_id
                              JOIN push_evaluation_runs run
                                ON run.id = job.source_run_id
                               AND run.project_id = job.project_id
                              JOIN push_evaluation_runs root
                                ON root.id = evaluation.root_run_id
                               AND root.project_id = job.project_id
                              CROSS JOIN observed
                             WHERE (
                                   (
                                       job.status IN ('READY', 'RETRY_WAIT')
                                       AND job.available_at <= observed.now
                                   )
                                   OR (
                                       job.status = 'RUNNING'
                                       AND job.lease_expires_at <= observed.now
                                   )
                               )
                               AND evaluation.status IN (
                                   'QUEUED', 'VALIDATING',
                                   'EVALUATING', 'AGGREGATING'
                               )
                               AND NOT evaluation.contributes_to_batch_verdict
                               AND evaluation.approval_id IS NOT NULL
                               AND run.status = 'COMPLETED'
                               AND run.source_state = 'AVAILABLE'
                               AND run.source_expires_at > observed.now
                               AND root.source_state = 'AVAILABLE'
                               AND root.source_expires_at > observed.now
                               AND route.source_state = 'AVAILABLE'
                               AND route.content_visibility = 'AVAILABLE'
                               AND content.content_visibility = 'AVAILABLE'
                               AND content.retention_deadline > observed.now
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

    private Mono<Resource> replayCreate(
            StoredCommand existing,
            CreateCommand command
    ) {
        if (existing.commandType() != CommandType.CREATE
                || !existing.sourceRunId().equals(command.sourceRunId())
                || !existing.sourceRowId().equals(command.sourceRowId())
                 || !existing.requestFingerprint().equals(
                 command.requestFingerprint())
                 || existing.operationGeneration()
                 != command.operationGeneration()) {
            return Mono.error(conflict("IDEMPOTENCY_KEY_REUSED"));
        }
        return Mono.just(existing.resource());
    }

    private Mono<Resource> replayRetry(
            StoredCommand existing,
            RetryCommand command
    ) {
        if (existing.commandType() != CommandType.TECHNICAL_RETRY
                || !existing.sourceRunId().equals(command.sourceRunId())
                || !existing.sourceRowId().equals(command.sourceRowId())
                || !existing.rowEvaluationId().equals(
                command.rowEvaluationId())
                 || !existing.requestFingerprint().equals(
                 command.requestFingerprint())
                 || existing.operationGeneration()
                 != command.operationGeneration()) {
            return Mono.error(conflict("IDEMPOTENCY_KEY_REUSED"));
        }
        return Mono.just(existing.resource());
    }

    private Mono<Resource> createLocked(CreateCommand command) {
        return lockSourceRun(command.projectId(), command.sourceRunId())
                .flatMap(run -> {
                    validateSourceRun(run, command.occurredAt());
                    return lockSourceRow(command)
                            .flatMap(row -> {
                                validateSourceRow(
                                        row,
                                        command.expectedRowVersion()
                                );
                                return lockLatestEvaluation(
                                                command.projectId(),
                                                row
                                        )
                                        .flatMap(parent -> {
                                            validateParent(
                                                    run,
                                                    row,
                                                    parent,
                                                    command
                                            );
                                            return findActive(
                                                            command.projectId(),
                                                            run.rootRunId(),
                                                            row.originRowId()
                                                    )
                                                    .flatMap(active ->
                                                            Mono.<Resource>error(
                                                                    conflict(
                                                                            "ROW_EVALUATION_ALREADY_ACTIVE"
                                                                    )
                                                            ))
                                                    .switchIfEmpty(
                                                            Mono.defer(() ->
                                                                    insertCreatedRevision(
                                                                            command,
                                                                            run,
                                                                            row,
                                                                            parent
                                                                    )
                                                            )
                                                    );
                                        });
                            });
                });
    }

    private Mono<Resource> insertCreatedRevision(
            CreateCommand command,
            LockedRun run,
            LockedRow row,
            ParentEvaluation parent
    ) {
        UUID rowEvaluationId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();
        UUID contentRevisionId = command.mode()
                == EvaluationMode.SAME_CONTENT
                ? parent.contentRevisionId()
                : command.contentRevision().contentRevisionId();
        CacheStatus initialCache =
                command.semanticCachePolicy()
                        == SemanticCachePolicy.BYPASS
                        ? CacheStatus.BYPASSED
                        : CacheStatus.MISS;
        Mono<Void> content = command.mode()
                == EvaluationMode.SAME_CONTENT
                ? Mono.empty()
                : insertEditedContent(
                        command,
                        run,
                        row,
                        parent
                );
        return content
                .then(insertApproval(
                        approvalId,
                        rowEvaluationId,
                        command,
                        run
                ))
                .then(insertQueuedEvaluation(
                        rowEvaluationId,
                        approvalId,
                        contentRevisionId,
                        command,
                        run,
                        row,
                        parent,
                        initialCache
                ))
                .then(insertCommand(
                        commandId,
                        rowEvaluationId,
                        CommandType.CREATE,
                        command.projectId(),
                        command.sourceRunId(),
                        command.sourceRowId(),
                         command.idempotencyKeyHash(),
                         command.requestFingerprint(),
                         command.operationGeneration(),
                         command.actorId(),
                        command.reason(),
                        "CREATE_" + command.mode().name(),
                        null,
                        1,
                        command.occurredAt()
                ))
                .then(insertQueuedAttempt(
                        rowEvaluationId,
                        1,
                        "INITIAL",
                        initialCache,
                        command.occurredAt()
                ))
                .then(insertReadyJob(
                        rowEvaluationId,
                        commandId,
                        command,
                        command.occurredAt()
                ))
                .then(updateLatestPointer(
                        command.projectId(),
                        command.sourceRunId(),
                        command.sourceRowId(),
                        parent.id(),
                        command.expectedRowVersion(),
                        rowEvaluationId,
                        command.occurredAt()
                ))
                .then(auditOutbox.started(
                        command,
                        rowEvaluationId,
                        commandId,
                        parent.revisionNumber() + 1,
                        parent.id(),
                        command.mode() == EvaluationMode.SAME_CONTENT
                                ? parent.contentHash()
                                : command.contentRevision().contentHash(),
                        parent.status()
                ))
                .then(loadResource(rowEvaluationId));
    }

    private Mono<Resource> retryLocked(RetryCommand command) {
        return lockSourceRun(command.projectId(), command.sourceRunId())
                .flatMap(run -> {
                    validateSourceRun(run, command.occurredAt());
                    return lockRetryRow(command)
                            .flatMap(row -> {
                                validateRetryRow(row, command);
                                return lockRetryEvaluation(command)
                                        .flatMap(evaluation -> {
                                            if (evaluation.status()
                                                    != RowEvaluationStatus.FAILED) {
                                                return Mono.error(conflict(
                                                        "TECHNICAL_RETRY_NOT_AVAILABLE"
                                                ));
                                            }
                                            return lockRetryJob(command)
                                                    .flatMap(job ->
                                                            retryFailedLocked(
                                                                    command,
                                                                    row,
                                                                    evaluation,
                                                                    job
                                                            ));
                                        });
                            });
                });
    }

    private Mono<Resource> retryFailedLocked(
            RetryCommand command,
            LockedRow row,
            RetryEvaluation evaluation,
            RetryJob job
    ) {
        if (!"FAILED".equals(job.status())
                || job.completedAt() == null
                || evaluation.completedAt() == null) {
            return Mono.error(conflict(
                    "TECHNICAL_RETRY_NOT_AVAILABLE"
            ));
        }
        Instant occurredAt = latest(
                command.occurredAt(),
                job.completedAt(),
                evaluation.completedAt()
        );
        int nextAttempt = job.attemptCount() + 1;
        UUID commandId = UUID.randomUUID();
        return insertCommand(
                        commandId,
                        command.rowEvaluationId(),
                        CommandType.TECHNICAL_RETRY,
                        command.projectId(),
                        command.sourceRunId(),
                        command.sourceRowId(),
                         command.idempotencyKeyHash(),
                         command.requestFingerprint(),
                         command.operationGeneration(),
                         command.actorId(),
                        "TECHNICAL_RETRY",
                        "TECHNICAL_RETRY",
                        RowEvaluationStatus.FAILED,
                        nextAttempt,
                        occurredAt
                )
                // V482 guards require command -> READY job -> FAILED
                // evaluation, in this exact transactional order.
                .then(requeueFailedJob(
                        command,
                        job,
                        commandId,
                        occurredAt
                ))
                .then(requeueFailedEvaluation(
                        command,
                        evaluation,
                        occurredAt
                ))
                .then(insertQueuedAttempt(
                        command.rowEvaluationId(),
                        nextAttempt,
                        "TECHNICAL_RETRY",
                        evaluation.cacheStatus(),
                        occurredAt
                ))
                .then(updateLatestPointer(
                        command.projectId(),
                        command.sourceRunId(),
                        command.sourceRowId(),
                        command.rowEvaluationId(),
                        row.rowVersion(),
                        command.rowEvaluationId(),
                        occurredAt
                ))
                .then(auditOutbox.retryRequested(
                        command,
                        commandId,
                        nextAttempt,
                        occurredAt,
                        evaluation.status()
                ))
                .then(loadResource(command.rowEvaluationId()));
    }

    private Mono<UUID> lockProject(UUID projectId) {
        return database.sql("""
                        SELECT id
                          FROM test_case_projects
                         WHERE id = :projectId
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    private Mono<LockedRun> lockSourceRun(
            UUID projectId,
            UUID runId
    ) {
        return database.sql("""
                        SELECT run.status, run.source_state,
                               run.source_expires_at,
                               COALESCE(run.root_run_id, run.id)
                                   AS root_run_id,
                               run.config_fingerprint,
                               root.source_state AS root_source_state,
                               root.source_expires_at
                                   AS root_source_expires_at
                          FROM push_evaluation_runs run
                          JOIN push_evaluation_runs root
                            ON root.project_id = run.project_id
                           AND root.id =
                               COALESCE(run.root_run_id, run.id)
                         WHERE run.project_id = :projectId
                           AND run.id = :runId
                         FOR UPDATE OF run
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new LockedRun(
                        row.get("status", String.class),
                        row.get("source_state", String.class),
                        rowReaders.read(row).nullableInstant(
                                "source_expires_at"
                        ),
                        row.get("root_run_id", UUID.class),
                        row.get("config_fingerprint", String.class),
                        row.get("root_source_state", String.class),
                        rowReaders.read(row).nullableInstant(
                                "root_source_expires_at"
                        )
                ))
                .one();
    }

    private Mono<LockedRow> lockSourceRow(CreateCommand command) {
        return database.sql("""
                        SELECT id, run_id, row_number, origin_row_id,
                               user_id_hmac, content_hash,
                               latest_row_evaluation_id, row_version,
                               source_state, content_visibility
                          FROM push_evaluation_rows
                         WHERE project_id = :projectId
                           AND run_id = :sourceRunId
                           AND id = :sourceRowId
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .map((row, metadata) -> lockedRow(row))
                .one();
    }

    private Mono<LockedRow> lockRetryRow(RetryCommand command) {
        return database.sql("""
                        SELECT id, run_id, row_number, origin_row_id,
                               user_id_hmac, content_hash,
                               latest_row_evaluation_id, row_version,
                               source_state, content_visibility
                          FROM push_evaluation_rows
                         WHERE project_id = :projectId
                           AND run_id = :sourceRunId
                           AND id = :sourceRowId
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .map((row, metadata) -> lockedRow(row))
                .one();
    }

    private LockedRow lockedRow(io.r2dbc.spi.Row row) {
        return new LockedRow(
                row.get("id", UUID.class),
                row.get("run_id", UUID.class),
                rowReaders.read(row).requiredInt("row_number"),
                row.get("origin_row_id", UUID.class),
                row.get("user_id_hmac", String.class),
                row.get("content_hash", String.class),
                row.get("latest_row_evaluation_id", UUID.class),
                rowReaders.read(row).requiredLong("row_version"),
                row.get("source_state", String.class),
                row.get("content_visibility", String.class)
        );
    }

    private Mono<ParentEvaluation> lockLatestEvaluation(
            UUID projectId,
            LockedRow sourceRow
    ) {
        if (sourceRow.latestEvaluationId() == null) {
            return Mono.empty();
        }
        return database.sql("""
                        SELECT evaluation.id, evaluation.root_run_id,
                               evaluation.source_row_id,
                               evaluation.origin_row_id,
                               evaluation.content_revision_id,
                               evaluation.revision_number,
                               evaluation.status,
                               evaluation.profile_version,
                               evaluation.rule_version,
                               evaluation.prompt_version,
                               evaluation.rubric_version,
                               evaluation.model_capability_profile_version,
                               evaluation.model_fingerprint,
                               evaluation.calibration_profile_version,
                               evaluation.recommendation_policy_version,
                               content.content_hash,
                               content.encrypted_artifact_locator,
                               content.content_visibility,
                               content.retention_deadline,
                               (
                                   SELECT max(lineage.revision_number)
                                     FROM push_row_evaluations lineage
                                    WHERE lineage.project_id =
                                        evaluation.project_id
                                      AND lineage.root_run_id =
                                        evaluation.root_run_id
                                      AND lineage.origin_row_id =
                                        evaluation.origin_row_id
                               ) AS lineage_max_revision
                          FROM push_row_evaluations evaluation
                          JOIN push_content_revisions content
                            ON content.id =
                               evaluation.content_revision_id
                           AND content.project_id =
                               evaluation.project_id
                           AND content.origin_row_id =
                               evaluation.origin_row_id
                         WHERE evaluation.project_id = :projectId
                           AND evaluation.id = :evaluationId
                           AND evaluation.source_row_id = :sourceRowId
                         FOR UPDATE OF evaluation, content
                        """)
                .bind("projectId", projectId)
                .bind(
                        "evaluationId",
                        sourceRow.latestEvaluationId()
                )
                .bind("sourceRowId", sourceRow.id())
                .map((row, metadata) -> new ParentEvaluation(
                        row.get("id", UUID.class),
                        row.get("root_run_id", UUID.class),
                        row.get("source_row_id", UUID.class),
                        row.get("origin_row_id", UUID.class),
                        row.get("content_revision_id", UUID.class),
                        rowReaders.read(row).requiredInt("revision_number"),
                        RowEvaluationStatus.valueOf(
                                row.get("status", String.class)
                        ),
                        rowReaders.read(row).requiredInt("profile_version"),
                        row.get("rule_version", String.class),
                        row.get("prompt_version", String.class),
                        row.get("rubric_version", String.class),
                        row.get(
                                "model_capability_profile_version",
                                String.class
                        ),
                        row.get("model_fingerprint", String.class),
                        row.get(
                                "calibration_profile_version",
                                String.class
                        ),
                        row.get(
                                "recommendation_policy_version",
                                String.class
                        ),
                        row.get("content_hash", String.class),
                        row.get(
                                "encrypted_artifact_locator",
                                String.class
                        ),
                        row.get("content_visibility", String.class),
                        rowReaders.read(row).nullableInstant(
                                "retention_deadline"
                        ),
                        rowReaders.read(row).requiredInt(
                                "lineage_max_revision"
                        )
                ))
                .one();
    }

    private Mono<UUID> findActive(
            UUID projectId,
            UUID rootRunId,
            UUID originRowId
    ) {
        return database.sql("""
                        SELECT id
                          FROM push_row_evaluations
                         WHERE project_id = :projectId
                           AND root_run_id = :rootRunId
                           AND origin_row_id = :originRowId
                           AND status IN (
                               'QUEUED', 'VALIDATING',
                               'EVALUATING', 'AGGREGATING'
                           )
                         LIMIT 1
                        """)
                .bind("projectId", projectId)
                .bind("rootRunId", rootRunId)
                .bind("originRowId", originRowId)
                .map((row, metadata) -> row.get("id", UUID.class))
                .one();
    }

    private void validateSourceRun(
            LockedRun run,
            Instant occurredAt
    ) {
        if (!"COMPLETED".equals(run.status())) {
            throw conflict("SOURCE_RUN_NOT_COMPLETED");
        }
        if (!"AVAILABLE".equals(run.sourceState())
                || !"AVAILABLE".equals(run.rootSourceState())
                || run.sourceExpiresAt() == null
                || run.rootSourceExpiresAt() == null
                || !run.sourceExpiresAt().isAfter(occurredAt)
                || !run.rootSourceExpiresAt().isAfter(occurredAt)) {
            throw gone("SOURCE_EXPIRED");
        }
    }

    private static void validateSourceRow(
            LockedRow row,
            long expectedVersion
    ) {
        if (!"AVAILABLE".equals(row.sourceState())
                || !"AVAILABLE".equals(row.contentVisibility())) {
            throw gone("SOURCE_EXPIRED");
        }
        if (row.rowVersion() != expectedVersion) {
            throw preconditionFailed("ROW_VERSION_MISMATCH");
        }
        if (row.latestEvaluationId() == null) {
            throw conflict("SOURCE_ROW_EVALUATION_NOT_COMPLETED");
        }
    }

    private static void validateRetryRow(
            LockedRow row,
            RetryCommand command
    ) {
        if (!"AVAILABLE".equals(row.sourceState())
                || !"AVAILABLE".equals(row.contentVisibility())) {
            throw gone("SOURCE_EXPIRED");
        }
        if (!command.rowEvaluationId().equals(
                row.latestEvaluationId())) {
            throw conflict("HISTORICAL_REVISION_IMMUTABLE");
        }
    }

    private static void validateParent(
            LockedRun run,
            LockedRow row,
            ParentEvaluation parent,
            CreateCommand command
    ) {
        if (parent.status() != RowEvaluationStatus.COMPLETED) {
            throw conflict("SOURCE_ROW_EVALUATION_NOT_COMPLETED");
        }
        if (!parent.id().equals(row.latestEvaluationId())
                || !parent.sourceRowId().equals(row.id())
                || !parent.originRowId().equals(row.originRowId())
                || !parent.rootRunId().equals(run.rootRunId())
                || parent.revisionNumber()
                != parent.lineageMaximumRevision()) {
            throw conflict("HISTORICAL_REVISION_IMMUTABLE");
        }
        if (!"AVAILABLE".equals(parent.contentVisibility())
                || parent.contentRetentionDeadline() == null
                || !parent.contentRetentionDeadline().isAfter(
                command.occurredAt())) {
            throw gone("SOURCE_EXPIRED");
        }
        if (command.mode() == EvaluationMode.EDITED_CONTENT) {
            ContentRevisionDraft draft = command.contentRevision();
            if (draft.contentHash().equals(parent.contentHash())) {
                throw conflict("EDITED_CONTENT_UNCHANGED");
            }
            ArtifactCoordinate coordinate = artifactCoordinate(
                    command.projectId(),
                    draft.encryptedArtifactLocator()
            );
            if (!coordinate.runId().equals(command.sourceRunId())
                    || !coordinate.artifactId().equals(
                    draft.contentRevisionId())) {
                throw new IllegalArgumentException(
                        "Edited content artifact coordinate is invalid"
                );
            }
        }
    }

    private Mono<Void> insertEditedContent(
            CreateCommand command,
            LockedRun run,
            LockedRow row,
            ParentEvaluation parent
    ) {
        ContentRevisionDraft draft = command.contentRevision();
        return database.sql("""
                        INSERT INTO push_content_revisions (
                            id, project_id, origin_row_id,
                            parent_content_revision_id, content_hash,
                            encrypted_artifact_locator,
                            content_visibility, created_by,
                            created_at, retention_deadline
                        )
                        SELECT :id, :projectId, :originRowId,
                               :parentContentRevisionId, :contentHash,
                               :locator, 'AVAILABLE', :createdBy,
                               :createdAt, :retentionDeadline
                         WHERE NOT EXISTS (
                             SELECT 1
                               FROM push_content_revisions existing
                              WHERE existing.project_id = :projectId
                                AND existing.origin_row_id =
                                    :originRowId
                                AND existing.content_hash =
                                    :contentHash
                         )
                        """)
                .bind("id", draft.contentRevisionId())
                .bind("projectId", command.projectId())
                .bind("originRowId", row.originRowId())
                .bind(
                        "parentContentRevisionId",
                        parent.contentRevisionId()
                )
                .bind("contentHash", draft.contentHash())
                .bind(
                        "locator",
                        draft.encryptedArtifactLocator()
                )
                .bind("createdBy", command.actorId())
                .bind("createdAt", timestamp(command.occurredAt()))
                .bind(
                        "retentionDeadline",
                        timestamp(run.rootSourceExpiresAt())
                )
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(conflict(
                                "EDITED_CONTENT_ALREADY_EXISTS"
                        )));
    }

    private Mono<Void> insertApproval(
            UUID approvalId,
            UUID rowEvaluationId,
            CreateCommand command,
            LockedRun run
    ) {
        return database.sql("""
                        INSERT INTO push_semantic_execution_approvals (
                            id, project_id, run_id,
                            evaluation_subject_type,
                            evaluation_subject_id, agent_name,
                            config_fingerprint, permission_code,
                            authorized_read_scopes,
                            authorized_write_scopes, status,
                            created_by, created_at, expires_at
                        ) VALUES (
                            :id, :projectId, :runId,
                            'ROW_REVISION', :evaluationSubjectId,
                            :agentName, :configFingerprint,
                            :permissionCode,
                            CAST(:readScopes AS jsonb),
                            CAST(:writeScopes AS jsonb), 'ACTIVE',
                            :createdBy, :createdAt, :expiresAt
                        )
                        """)
                .bind("id", approvalId)
                .bind("projectId", command.projectId())
                .bind("runId", command.sourceRunId())
                .bind("evaluationSubjectId", rowEvaluationId)
                .bind("agentName", AGENT_NAME)
                .bind("configFingerprint", run.configFingerprint())
                .bind("permissionCode", PERMISSION)
                .bind("readScopes", READ_SCOPES)
                .bind("writeScopes", WRITE_SCOPES)
                .bind("createdBy", command.actorId())
                .bind("createdAt", timestamp(command.occurredAt()))
                .bind(
                        "expiresAt",
                        timestamp(run.rootSourceExpiresAt())
                )
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Row revision approval was not inserted"
                ));
    }

    private Mono<Void> insertQueuedEvaluation(
            UUID rowEvaluationId,
            UUID approvalId,
            UUID contentRevisionId,
            CreateCommand command,
            LockedRun run,
            LockedRow row,
            ParentEvaluation parent,
            CacheStatus initialCache
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_row_evaluations (
                            id, project_id, source_run_id, root_run_id,
                            source_row_id, origin_row_id,
                            parent_row_evaluation_id,
                            content_revision_id, revision_number,
                            trigger, status,
                            contributes_to_batch_verdict,
                            system_verdict, quality_score, max_severity,
                            semantic_state, profile_version, rule_version,
                            prompt_version, rubric_version,
                            model_capability_profile_version,
                            model_fingerprint,
                            calibration_profile_version,
                            calibration_status,
                            recommendation_policy_version,
                            improvement_plan_json,
                            evaluation_fingerprint,
                            semantic_cache_policy, cache_status,
                            latest_semantic_execution_id, approval_id,
                            attempt_count, version,
                            idempotency_key_hash,
                            request_fingerprint, command_reason,
                            display_metrics_json,
                            requires_human_review,
                            failure_code, created_by, created_at,
                            started_at, completed_at
                        ) VALUES (
                            :id, :projectId, :sourceRunId, :rootRunId,
                            :sourceRowId, :originRowId,
                            :parentRowEvaluationId,
                            :contentRevisionId, :revisionNumber,
                            :trigger, 'QUEUED', FALSE,
                            NULL, NULL, NULL,
                            'NOT_REQUESTED', :profileVersion,
                            :ruleVersion, :promptVersion,
                            :rubricVersion,
                            :modelCapabilityProfileVersion,
                            :modelFingerprint,
                            :calibrationProfileVersion,
                            'NOT_APPLICABLE',
                            :recommendationPolicyVersion,
                            CAST(:improvementPlan AS jsonb), NULL,
                            :semanticCachePolicy, :cacheStatus,
                            NULL, :approvalId, 0, 0,
                            :idempotencyKeyHash,
                            :requestFingerprint, :commandReason,
                            '{}'::jsonb, FALSE,
                            NULL, :createdBy, :createdAt,
                            NULL, NULL
                        )
                        """)
                .bind("id", rowEvaluationId)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("rootRunId", run.rootRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("originRowId", row.originRowId())
                .bind("parentRowEvaluationId", parent.id())
                .bind("contentRevisionId", contentRevisionId)
                .bind(
                        "revisionNumber",
                        parent.revisionNumber() + 1
                )
                .bind("trigger", command.mode().name())
                .bind("profileVersion", parent.profileVersion())
                .bind("ruleVersion", parent.ruleVersion())
                .bind(
                        "recommendationPolicyVersion",
                        command.semanticVersions()
                                .recommendationPolicyVersion()
                )
                .bind(
                        "improvementPlan",
                        INCOMPLETE_IMPROVEMENT_PLAN
                )
                .bind(
                        "semanticCachePolicy",
                        command.semanticCachePolicy().name()
                )
                .bind("cacheStatus", initialCache.name())
                .bind("approvalId", approvalId)
                .bind(
                        "idempotencyKeyHash",
                        command.idempotencyKeyHash()
                )
                .bind(
                        "requestFingerprint",
                        command.requestFingerprint()
                )
                .bind("commandReason", command.reason())
                .bind("createdBy", command.actorId())
                .bind("createdAt", timestamp(command.occurredAt()));
        spec = nullableText(
                spec,
                "promptVersion",
                command.semanticVersions().promptVersion()
        );
        spec = nullableText(
                spec,
                "rubricVersion",
                command.semanticVersions().rubricVersion()
        );
        spec = nullableText(
                spec,
                "modelCapabilityProfileVersion",
                command.semanticVersions()
                        .modelCapabilityProfileVersion()
        );
        spec = nullableText(
                spec,
                "modelFingerprint",
                command.semanticVersions().modelFingerprint()
        );
        spec = nullableText(
                spec,
                "calibrationProfileVersion",
                command.semanticVersions()
                        .calibrationProfileVersion()
        );
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Queued row evaluation was not inserted"
                ));
    }

    private Mono<Void> insertCommand(
            UUID commandId,
            UUID rowEvaluationId,
            CommandType commandType,
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            String idempotencyKeyHash,
            String requestFingerprint,
            long operationGeneration,
            String actorId,
            String reason,
            String reasonCode,
            RowEvaluationStatus previousStatus,
            int nextAttempt,
            Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_row_evaluation_commands (
                            id, project_id, source_run_id,
                            source_row_id, row_evaluation_id,
                             command_type, idempotency_key_hash,
                             request_fingerprint, operation_generation,
                             actor_id, reason,
                            reason_code,
                            previous_evaluation_status,
                            result_evaluation_status,
                            next_attempt_number, occurred_at
                        ) VALUES (
                            :id, :projectId, :sourceRunId,
                            :sourceRowId, :rowEvaluationId,
                             :commandType, :idempotencyKeyHash,
                             :requestFingerprint, :operationGeneration,
                             :actorId, :reason,
                            :reasonCode, :previousStatus,
                            'QUEUED', :nextAttempt, :occurredAt
                        )
                        """)
                .bind("id", commandId)
                .bind("projectId", projectId)
                .bind("sourceRunId", sourceRunId)
                .bind("sourceRowId", sourceRowId)
                .bind("rowEvaluationId", rowEvaluationId)
                .bind("commandType", commandType.name())
                 .bind("idempotencyKeyHash", idempotencyKeyHash)
                 .bind("requestFingerprint", requestFingerprint)
                 .bind("operationGeneration", operationGeneration)
                .bind("actorId", actorId)
                .bind("reason", reason)
                .bind("reasonCode", reasonCode)
                .bind("nextAttempt", nextAttempt)
                .bind("occurredAt", timestamp(occurredAt));
        spec = previousStatus == null
                ? spec.bindNull("previousStatus", String.class)
                : spec.bind("previousStatus", previousStatus.name());
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Row evaluation command was not inserted"
                ));
    }

    private Mono<Void> insertQueuedAttempt(
            UUID rowEvaluationId,
            int attemptNumber,
            String trigger,
            CacheStatus cacheStatus,
            Instant occurredAt
    ) {
        UUID attemptId = PushStableIds.forFact(
                rowEvaluationId,
                "attempt",
                Integer.toString(attemptNumber)
        );
        return database.sql("""
                        INSERT INTO push_row_evaluation_attempts (
                            id, row_evaluation_id, attempt_number,
                            trigger, status, cache_status,
                            started_at, completed_at
                        ) VALUES (
                            :id, :rowEvaluationId, :attemptNumber,
                            :trigger, 'QUEUED', :cacheStatus,
                            :startedAt, NULL
                        )
                        """)
                .bind("id", attemptId)
                .bind("rowEvaluationId", rowEvaluationId)
                .bind("attemptNumber", attemptNumber)
                .bind("trigger", trigger)
                .bind("cacheStatus", cacheStatus.name())
                .bind("startedAt", timestamp(occurredAt))
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Queued row evaluation attempt was not inserted"
                ));
    }

    private Mono<Void> insertReadyJob(
            UUID rowEvaluationId,
            UUID commandId,
            CreateCommand command,
            Instant occurredAt
    ) {
        return database.sql("""
                        INSERT INTO push_row_evaluation_jobs (
                            row_evaluation_id, project_id,
                            source_run_id, source_row_id,
                            status, last_command_id,
                            lease_owner, lease_token,
                            lease_expires_at, available_at,
                            attempt_count, version, failure_code,
                            created_at, updated_at, started_at,
                            failed_at, completed_at
                        ) VALUES (
                            :rowEvaluationId, :projectId,
                            :sourceRunId, :sourceRowId,
                            'READY', :lastCommandId,
                            NULL, NULL, NULL, :availableAt,
                            0, 0, NULL, :createdAt, :updatedAt,
                            NULL, NULL, NULL
                        )
                        """)
                .bind("rowEvaluationId", rowEvaluationId)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("lastCommandId", commandId)
                .bind("availableAt", timestamp(occurredAt))
                .bind("createdAt", timestamp(occurredAt))
                .bind("updatedAt", timestamp(occurredAt))
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Ready row evaluation job was not inserted"
                ));
    }

    private Mono<Void> updateLatestPointer(
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            UUID expectedLatest,
            long expectedRowVersion,
            UUID newLatest,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_rows
                           SET latest_row_evaluation_id = :newLatest,
                               row_version = row_version + 1,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND run_id = :sourceRunId
                           AND id = :sourceRowId
                           AND latest_row_evaluation_id =
                               :expectedLatest
                           AND row_version = :expectedRowVersion
                        """)
                .bind("newLatest", newLatest)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", projectId)
                .bind("sourceRunId", sourceRunId)
                .bind("sourceRowId", sourceRowId)
                .bind("expectedLatest", expectedLatest)
                .bind("expectedRowVersion", expectedRowVersion)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Row latest revision pointer lost its fence"
                ));
    }

    private Mono<RetryEvaluation> lockRetryEvaluation(
            RetryCommand command
    ) {
        return database.sql("""
                        SELECT status, version, attempt_count,
                               cache_status, completed_at
                          FROM push_row_evaluations
                         WHERE project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND id = :rowEvaluationId
                           AND NOT contributes_to_batch_verdict
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .map((row, metadata) -> new RetryEvaluation(
                        RowEvaluationStatus.valueOf(
                                row.get("status", String.class)
                        ),
                        rowReaders.read(row).requiredLong("version"),
                        rowReaders.read(row).requiredInt("attempt_count"),
                        CacheStatus.valueOf(
                                row.get("cache_status", String.class)
                        ),
                        rowReaders.read(row).nullableInstant("completed_at")
                ))
                .one();
    }

    private Mono<RetryJob> lockRetryJob(RetryCommand command) {
        return database.sql("""
                        SELECT status, attempt_count, version,
                               completed_at
                          FROM push_row_evaluation_jobs
                         WHERE project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND row_evaluation_id = :rowEvaluationId
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .map((row, metadata) -> new RetryJob(
                        row.get("status", String.class),
                        rowReaders.read(row).requiredInt("attempt_count"),
                        rowReaders.read(row).requiredLong("version"),
                        rowReaders.read(row).nullableInstant("completed_at")
                ))
                .one();
    }

    private Mono<Void> requeueFailedJob(
            RetryCommand command,
            RetryJob job,
            UUID commandId,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'READY',
                               last_command_id = :commandId,
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               available_at = :occurredAt,
                               version = version + 1,
                               failure_code = NULL,
                               updated_at = :occurredAt,
                               failed_at = NULL,
                               completed_at = NULL
                         WHERE project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND row_evaluation_id = :rowEvaluationId
                           AND status = 'FAILED'
                           AND version = :expectedVersion
                           AND attempt_count = :attemptCount
                        """)
                .bind("commandId", commandId)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("expectedVersion", job.version())
                .bind("attemptCount", job.attemptCount())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Failed row evaluation job retry lost its fence"
                ));
    }

    private Mono<Void> requeueFailedEvaluation(
            RetryCommand command,
            RetryEvaluation evaluation,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'QUEUED',
                               failure_code = NULL,
                               completed_at = NULL,
                               version = version + 1
                         WHERE project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND id = :rowEvaluationId
                           AND status = 'FAILED'
                           AND version = :expectedVersion
                           AND attempt_count = :attemptCount
                           AND completed_at <= :occurredAt
                        """)
                .bind("projectId", command.projectId())
                .bind("sourceRunId", command.sourceRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("expectedVersion", evaluation.version())
                .bind("attemptCount", evaluation.attemptCount())
                .bind("occurredAt", timestamp(occurredAt))
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Failed row evaluation retry lost its fence"
                ));
    }

    private Mono<StoredCommand> findCommand(
            UUID projectId,
            String idempotencyKeyHash
    ) {
        return database.sql("""
                        SELECT command.command_type,
                               command.source_run_id,
                               command.source_row_id,
                                command.row_evaluation_id,
                                command.request_fingerprint,
                                command.operation_generation,
                               evaluation.origin_row_id,
                               evaluation.parent_row_evaluation_id,
                               evaluation.revision_number,
                               evaluation.status,
                               evaluation.contributes_to_batch_verdict,
                               evaluation.semantic_cache_policy,
                               evaluation.cache_status,
                               evaluation.version AS evaluation_version,
                               evaluation.attempt_count,
                               route.row_version
                          FROM push_row_evaluation_commands command
                          JOIN push_row_evaluations evaluation
                            ON evaluation.project_id =
                               command.project_id
                           AND evaluation.source_run_id =
                               command.source_run_id
                           AND evaluation.source_row_id =
                               command.source_row_id
                           AND evaluation.id =
                               command.row_evaluation_id
                          JOIN push_evaluation_rows route
                            ON route.project_id =
                               evaluation.project_id
                           AND route.run_id =
                               evaluation.source_run_id
                           AND route.id =
                               evaluation.source_row_id
                         WHERE command.project_id = :projectId
                           AND command.idempotency_key_hash =
                               :idempotencyKeyHash
                        """)
                .bind("projectId", projectId)
                .bind(
                        "idempotencyKeyHash",
                        idempotencyKeyHash
                )
                .map((row, metadata) -> {
                    UUID sourceRunId =
                            row.get("source_run_id", UUID.class);
                    UUID sourceRowId =
                            row.get("source_row_id", UUID.class);
                    UUID evaluationId =
                            row.get("row_evaluation_id", UUID.class);
                    Resource resource = new Resource(
                            evaluationId,
                            sourceRunId,
                            sourceRowId,
                            row.get("origin_row_id", UUID.class),
                            row.get(
                                    "parent_row_evaluation_id",
                                    UUID.class
                            ),
                            rowReaders.read(row).requiredInt(
                                    "revision_number"
                            ),
                            RowEvaluationStatus.valueOf(
                                    row.get("status", String.class)
                            ),
                            Boolean.TRUE.equals(row.get(
                                    "contributes_to_batch_verdict",
                                    Boolean.class
                            )),
                            SemanticCachePolicy.valueOf(row.get(
                                    "semantic_cache_policy",
                                    String.class
                            )),
                            CacheStatus.valueOf(row.get(
                                    "cache_status",
                                    String.class
                            )),
                            rowReaders.read(row).requiredLong("row_version"),
                            rowReaders.read(row).requiredLong(
                                    "evaluation_version"
                            ),
                            rowReaders.read(row).requiredInt("attempt_count")
                    );
                    return new StoredCommand(
                            CommandType.valueOf(
                                    row.get(
                                            "command_type",
                                            String.class
                                    )
                            ),
                            sourceRunId,
                            sourceRowId,
                            evaluationId,
                             row.get(
                                     "request_fingerprint",
                                     String.class
                             ),
                             rowReaders.read(row).requiredLong(
                                     "operation_generation"
                             ),
                             resource
                    );
                })
                .one();
    }

    private Mono<Resource> loadResource(UUID rowEvaluationId) {
        return database.sql("""
                        SELECT evaluation.id,
                               evaluation.source_run_id,
                               evaluation.source_row_id,
                               evaluation.origin_row_id,
                               evaluation.parent_row_evaluation_id,
                               evaluation.revision_number,
                               evaluation.status,
                               evaluation.contributes_to_batch_verdict,
                               evaluation.semantic_cache_policy,
                               evaluation.cache_status,
                               evaluation.version AS evaluation_version,
                               evaluation.attempt_count,
                               route.row_version
                          FROM push_row_evaluations evaluation
                          JOIN push_evaluation_rows route
                            ON route.project_id =
                               evaluation.project_id
                           AND route.run_id =
                               evaluation.source_run_id
                           AND route.id =
                               evaluation.source_row_id
                         WHERE evaluation.id = :rowEvaluationId
                        """)
                .bind("rowEvaluationId", rowEvaluationId)
                .map((row, metadata) -> resource(row))
                .one();
    }

    private Resource resource(io.r2dbc.spi.Row row) {
        return new Resource(
                row.get("id", UUID.class),
                row.get("source_run_id", UUID.class),
                row.get("source_row_id", UUID.class),
                row.get("origin_row_id", UUID.class),
                row.get("parent_row_evaluation_id", UUID.class),
                rowReaders.read(row).requiredInt("revision_number"),
                RowEvaluationStatus.valueOf(
                        row.get("status", String.class)
                ),
                Boolean.TRUE.equals(row.get(
                        "contributes_to_batch_verdict",
                        Boolean.class
                )),
                SemanticCachePolicy.valueOf(row.get(
                        "semantic_cache_policy",
                        String.class
                )),
                CacheStatus.valueOf(
                        row.get("cache_status", String.class)
                ),
                rowReaders.read(row).requiredLong("row_version"),
                rowReaders.read(row).requiredLong("evaluation_version"),
                rowReaders.read(row).requiredInt("attempt_count")
        );
    }

    private Mono<LockedWork> lockNextWork(Instant now) {
        return database.sql("""
                        SELECT job.row_evaluation_id,
                               job.project_id, job.source_run_id,
                               job.source_row_id,
                               job.status AS job_status,
                               job.attempt_count AS job_attempt_count,
                               job.version AS job_version,
                               evaluation.root_run_id,
                               evaluation.origin_row_id,
                               evaluation.parent_row_evaluation_id,
                               evaluation.revision_number,
                               evaluation.status AS evaluation_status,
                               evaluation.contributes_to_batch_verdict,
                               evaluation.semantic_cache_policy,
                               evaluation.cache_status,
                               evaluation.version AS evaluation_version,
                               evaluation.attempt_count
                                   AS evaluation_attempt_count,
                               evaluation.content_revision_id,
                               evaluation.approval_id,
                               evaluation.profile_version,
                               evaluation.rule_version,
                               evaluation.prompt_version,
                               evaluation.rubric_version,
                               evaluation
                                   .model_capability_profile_version,
                               evaluation.model_fingerprint,
                               evaluation.calibration_profile_version,
                               evaluation
                                   .recommendation_policy_version,
                               route.row_number, route.user_id_hmac,
                               route.row_version,
                               content.content_hash,
                               content.encrypted_artifact_locator,
                               content.retention_deadline,
                               run.config_fingerprint,
                               run.input_snapshot_json
                                   ->> 'campaignType'
                                   AS campaign_type,
                               run.input_snapshot_json
                                   ->> 'locale' AS locale,
                               lower(run.input_snapshot_json
                                   ->> 'platform')
                                   || '-v'
                                   || evaluation.profile_version
                                   AS platform_profile_version
                          FROM push_row_evaluation_jobs job
                          JOIN push_row_evaluations evaluation
                            ON evaluation.id =
                               job.row_evaluation_id
                           AND evaluation.project_id =
                               job.project_id
                           AND evaluation.source_run_id =
                               job.source_run_id
                           AND evaluation.source_row_id =
                               job.source_row_id
                          JOIN push_evaluation_rows route
                            ON route.id = job.source_row_id
                           AND route.project_id = job.project_id
                           AND route.run_id = job.source_run_id
                           AND route.latest_row_evaluation_id =
                               job.row_evaluation_id
                          JOIN push_content_revisions content
                            ON content.id =
                               evaluation.content_revision_id
                           AND content.project_id =
                               evaluation.project_id
                           AND content.origin_row_id =
                               evaluation.origin_row_id
                          JOIN push_evaluation_runs run
                            ON run.id = job.source_run_id
                           AND run.project_id = job.project_id
                          JOIN push_evaluation_runs root
                            ON root.id = evaluation.root_run_id
                           AND root.project_id = job.project_id
                         WHERE (
                               (
                                   job.status IN (
                                       'READY', 'RETRY_WAIT'
                                   )
                                   AND job.available_at <= :now
                               )
                               OR (
                                   job.status = 'RUNNING'
                                   AND job.lease_expires_at <= :now
                               )
                           )
                           AND evaluation.status IN (
                               'QUEUED', 'VALIDATING',
                               'EVALUATING', 'AGGREGATING'
                           )
                            AND NOT evaluation.contributes_to_batch_verdict
                            AND evaluation.approval_id IS NOT NULL
                           AND run.status = 'COMPLETED'
                           AND run.source_state = 'AVAILABLE'
                           AND run.source_expires_at > :now
                           AND root.source_state = 'AVAILABLE'
                           AND root.source_expires_at > :now
                           AND route.source_state = 'AVAILABLE'
                           AND route.content_visibility = 'AVAILABLE'
                           AND content.content_visibility = 'AVAILABLE'
                           AND content.retention_deadline > :now
                         ORDER BY
                               CASE
                                   WHEN job.status = 'RUNNING' THEN 0
                                   WHEN job.status = 'RETRY_WAIT' THEN 1
                                   ELSE 2
                               END,
                               job.available_at,
                               job.created_at,
                               job.row_evaluation_id
                         FOR UPDATE OF job, evaluation SKIP LOCKED
                         LIMIT 1
                        """)
                .bind("now", timestamp(now))
                .map((row, metadata) -> new LockedWork(
                        row.get("row_evaluation_id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("source_run_id", UUID.class),
                        row.get("source_row_id", UUID.class),
                        row.get("job_status", String.class),
                        rowReaders.read(row).requiredInt(
                                "job_attempt_count"
                        ),
                        rowReaders.read(row).requiredLong("job_version"),
                        row.get("root_run_id", UUID.class),
                        row.get("origin_row_id", UUID.class),
                        row.get(
                                "parent_row_evaluation_id",
                                UUID.class
                        ),
                        rowReaders.read(row).requiredInt("revision_number"),
                        RowEvaluationStatus.valueOf(
                                row.get(
                                        "evaluation_status",
                                        String.class
                                )
                        ),
                        Boolean.TRUE.equals(row.get(
                                "contributes_to_batch_verdict",
                                Boolean.class
                        )),
                        SemanticCachePolicy.valueOf(row.get(
                                "semantic_cache_policy",
                                String.class
                        )),
                        CacheStatus.valueOf(row.get(
                                "cache_status",
                                String.class
                        )),
                        rowReaders.read(row).requiredLong(
                                "evaluation_version"
                        ),
                         rowReaders.read(row).requiredInt(
                                 "evaluation_attempt_count"
                         ),
                         row.get("content_revision_id", UUID.class),
                         row.get("approval_id", UUID.class),
                         rowReaders.read(row).requiredInt("profile_version"),
                         row.get("rule_version", String.class),
                         row.get("prompt_version", String.class),
                         row.get("rubric_version", String.class),
                         row.get(
                                 "model_capability_profile_version",
                                 String.class
                         ),
                         row.get("model_fingerprint", String.class),
                         row.get(
                                 "calibration_profile_version",
                                 String.class
                         ),
                         row.get(
                                 "recommendation_policy_version",
                                 String.class
                         ),
                        rowReaders.read(row).requiredInt("row_number"),
                        row.get("user_id_hmac", String.class),
                        rowReaders.read(row).requiredLong("row_version"),
                        row.get("content_hash", String.class),
                        row.get(
                                 "encrypted_artifact_locator",
                                 String.class
                         ),
                         rowReaders.read(row).requiredInstant(
                                 "retention_deadline"
                         ),
                         row.get("config_fingerprint", String.class),
                         row.get("campaign_type", String.class),
                         row.get("locale", String.class),
                         row.get(
                                 "platform_profile_version",
                                 String.class
                         )
                 ))
                .one();
    }

    private Mono<LockedWork> promoteRetryWait(
            LockedWork work,
            Instant now
    ) {
        if (!"RETRY_WAIT".equals(work.jobStatus())) {
            return Mono.just(work);
        }
        return database.sql("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'READY',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               available_at = :now,
                               version = version + 1,
                               failure_code = NULL,
                               updated_at = :now,
                               failed_at = NULL
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND status = 'RETRY_WAIT'
                           AND version = :expectedVersion
                        """)
                .bind("now", timestamp(now))
                .bind("rowEvaluationId", work.rowEvaluationId())
                .bind("projectId", work.projectId())
                .bind("expectedVersion", work.jobVersion())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.just(work.withJob(
                                "READY",
                                work.jobAttemptCount(),
                                work.jobVersion() + 1
                        ))
                        : Mono.error(new FenceLostException()));
    }

    private Mono<ClaimedJob> claimLocked(
            LockedWork work,
            String leaseOwner,
            Instant claimedAt,
            Instant leaseExpiresAt
    ) {
        boolean recovered = "RUNNING".equals(work.jobStatus());
        if (!(recovered || "READY".equals(work.jobStatus()))) {
            return Mono.error(new IllegalStateException(
                    "Selected row evaluation job is not claimable"
            ));
        }
        int attemptNumber = work.jobAttemptCount() + 1;
        UUID leaseToken = UUID.randomUUID();
        Mono<Void> prepareAttempt = recovered
                ? expireAbandonedAttempt(work, claimedAt)
                        .then(insertQueuedAttempt(
                                work.rowEvaluationId(),
                                attemptNumber,
                                "TECHNICAL_RETRY",
                                work.cacheStatus(),
                                claimedAt
                        ))
                : Mono.empty();
        return prepareAttempt.then(database.sql("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'RUNNING',
                               lease_owner = :leaseOwner,
                               lease_token = :leaseToken,
                               lease_expires_at = :leaseExpiresAt,
                               attempt_count = :attemptNumber,
                               version = version + 1,
                               failure_code = NULL,
                               updated_at = :claimedAt,
                               started_at = COALESCE(
                                   started_at,
                                   :claimedAt
                               ),
                               failed_at = NULL,
                               completed_at = NULL
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = :expectedStatus
                           AND version = :expectedVersion
                        """)
                .bind("leaseOwner", leaseOwner)
                .bind("leaseToken", leaseToken)
                .bind(
                        "leaseExpiresAt",
                        timestamp(leaseExpiresAt)
                )
                .bind("attemptNumber", attemptNumber)
                .bind("claimedAt", timestamp(claimedAt))
                .bind("rowEvaluationId", work.rowEvaluationId())
                .bind("projectId", work.projectId())
                .bind("sourceRunId", work.sourceRunId())
                .bind("sourceRowId", work.sourceRowId())
                .bind("expectedStatus", work.jobStatus())
                .bind("expectedVersion", work.jobVersion())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? claimEvaluation(
                                work,
                                attemptNumber,
                                claimedAt
                        )
                        : Mono.error(new FenceLostException())))
                .then(startAttempt(
                        work.rowEvaluationId(),
                        attemptNumber
                ))
                .then(Mono.fromSupplier(() -> claimedJob(
                        work,
                        leaseOwner,
                        leaseToken,
                        leaseExpiresAt,
                        work.jobVersion() + 1,
                        work.evaluationVersion() + 1,
                        attemptNumber
                )));
    }

    private Mono<Void> expireAbandonedAttempt(
            LockedWork work,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluation_attempts
                           SET status = 'RETRYABLE_FAILURE',
                               failure_code =
                                   'ROW_EVALUATION_LEASE_EXPIRED',
                               completed_at = :occurredAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND attempt_number = :attemptNumber
                           AND status = 'RUNNING'
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("rowEvaluationId", work.rowEvaluationId())
                .bind("attemptNumber", work.jobAttemptCount())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> claimEvaluation(
            LockedWork work,
            int attemptNumber,
            Instant claimedAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'EVALUATING',
                               failure_code = NULL,
                               completed_at = NULL,
                               attempt_count = :attemptNumber,
                               version = version + 1,
                               started_at = COALESCE(
                                   started_at,
                                   :claimedAt
                               )
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = :expectedStatus
                           AND version = :expectedVersion
                           AND NOT contributes_to_batch_verdict
                        """)
                .bind("attemptNumber", attemptNumber)
                .bind("claimedAt", timestamp(claimedAt))
                .bind("rowEvaluationId", work.rowEvaluationId())
                .bind("projectId", work.projectId())
                .bind("sourceRunId", work.sourceRunId())
                .bind("sourceRowId", work.sourceRowId())
                .bind(
                        "expectedStatus",
                        work.evaluationStatus().name()
                )
                .bind(
                        "expectedVersion",
                        work.evaluationVersion()
                )
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> startAttempt(
            UUID rowEvaluationId,
            int attemptNumber
    ) {
        return database.sql("""
                        UPDATE push_row_evaluation_attempts
                           SET status = 'RUNNING',
                               failure_code = NULL,
                               completed_at = NULL
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND attempt_number = :attemptNumber
                           AND status = 'QUEUED'
                        """)
                .bind("rowEvaluationId", rowEvaluationId)
                .bind("attemptNumber", attemptNumber)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private static ClaimedJob claimedJob(
            LockedWork work,
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt,
            long jobVersion,
            long evaluationVersion,
            int attemptNumber
    ) {
        ArtifactCoordinate coordinate = artifactCoordinate(
                work.projectId(),
                work.encryptedArtifactLocator()
        );
        Resource resource = new Resource(
                work.rowEvaluationId(),
                work.sourceRunId(),
                work.sourceRowId(),
                work.originRowId(),
                work.parentRowEvaluationId(),
                work.revisionNumber(),
                RowEvaluationStatus.EVALUATING,
                work.contributesToBatchVerdict(),
                work.semanticCachePolicy(),
                work.cacheStatus(),
                work.rowVersion(),
                evaluationVersion,
                attemptNumber
        );
        return new ClaimedJob(
                work.projectId(),
                work.rootRunId(),
                resource,
                work.rowNumber(),
                work.userIdHmac(),
                work.contentHash(),
                work.contentRevisionId(),
                coordinate.runId(),
                work.encryptedArtifactLocator(),
                work.profileVersion(),
                work.ruleVersion(),
                work.configFingerprint(),
                work.promptVersion(),
                work.rubricVersion(),
                work.modelCapabilityProfileVersion(),
                work.modelFingerprint(),
                work.calibrationProfileVersion(),
                work.recommendationPolicyVersion(),
                work.approvalId(),
                work.campaignType(),
                work.locale(),
                work.platformProfileVersion(),
                work.retentionDeadline(),
                leaseOwner,
                leaseToken,
                leaseExpiresAt,
                jobVersion,
                attemptNumber
        );
    }

    private Mono<LockedFencedJob> lockFencedJob(ClaimedJob job) {
        return database.sql(liveLeaseStatement("""
                        SELECT job.version, job.attempt_count,
                               command.actor_id
                          FROM push_row_evaluation_jobs job
                          JOIN push_row_evaluation_commands command
                            ON command.row_evaluation_id =
                               job.row_evaluation_id
                           AND command.id = job.last_command_id
                         WHERE job.row_evaluation_id = :rowEvaluationId
                           AND job.project_id = :projectId
                           AND job.source_run_id = :sourceRunId
                           AND job.source_row_id = :sourceRowId
                           AND job.status = 'RUNNING'
                           AND job.lease_owner = :leaseOwner
                           AND job.lease_token = :leaseToken
                           AND job.lease_expires_at > clock_timestamp()
                           AND job.version >= :claimVersion
                           AND job.attempt_count = :attemptNumber
                         FOR UPDATE OF job
                        """))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("claimVersion", job.jobVersion())
                .bind("attemptNumber", job.attemptNumber())
                .map((row, metadata) -> new LockedFencedJob(
                        rowReaders.read(row).requiredLong("version"),
                        rowReaders.read(row).requiredInt("attempt_count"),
                        row.get("actor_id", String.class)
                ))
                .one();
    }

    private Mono<LockedFencedEvaluation> lockFencedEvaluation(
            ClaimedJob job
    ) {
        return database.sql("""
                        SELECT version, status, attempt_count,
                               trigger
                          FROM push_row_evaluations
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'EVALUATING'
                           AND version =
                               :claimEvaluationVersion
                           AND attempt_count = :attemptNumber
                           AND NOT contributes_to_batch_verdict
                         FOR UPDATE
                        """)
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind(
                        "claimEvaluationVersion",
                        job.resource().evaluationVersion()
                )
                .bind("attemptNumber", job.attemptNumber())
                .map((row, metadata) -> new LockedFencedEvaluation(
                        rowReaders.read(row).requiredLong("version"),
                        RowEvaluationStatus.valueOf(
                                row.get("status", String.class)
                        ),
                        rowReaders.read(row).requiredInt("attempt_count"),
                        EvaluationMode.valueOf(
                                row.get("trigger", String.class)
                        )
                ))
                .one();
    }

    private Mono<Void> insertCompletionFacts(
            ClaimedJob job,
            Completion completion,
            PreparedPlan remediation
    ) {
        PersistedRowEvaluation evaluation = completion.evaluation();
        return insertReviewProjection(job, evaluation)
                .thenMany(Flux.fromIterable(
                                indexedFindings(evaluation)
                        )
                        .concatMap(indexed -> insertFinding(
                                job,
                                evaluation,
                                indexed,
                                remediation
                        ), 1))
                .then();
    }

    private Mono<ImprovementPlan> loadCompletionImprovementPlan(
            ClaimedJob job,
            Completion completion
    ) {
        PersistedRowEvaluation evaluation = completion.evaluation();
        return database.sql("""
                        SELECT id, rule_code, severity, source,
                               remediation_status,
                               remediation_reason_code,
                               remediation_action_code,
                               remediation_target_fields,
                               remediation_guidance,
                               remediation_constraints_json,
                               requires_external_fact,
                               remediation_source,
                               remediation_validation_status,
                               remediation_definition_version
                          FROM push_evaluation_findings
                         WHERE project_id = :projectId
                           AND run_id = :sourceRunId
                           AND row_id = :sourceRowId
                           AND row_evaluation_id = :rowEvaluationId
                         ORDER BY id
                        """)
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .map((row, metadata) -> storedPlanFindings.map(row))
                .all()
                .collectList()
                .map(findings -> {
                    long deterministicCount = findings.stream()
                            .filter(item -> "DETERMINISTIC".equals(
                                    item.source()
                            ))
                            .count();
                    long semanticCount = findings.stream()
                            .filter(item -> "SEMANTIC".equals(
                                    item.source()
                            ))
                            .count();
                    boolean unsupportedSource = findings.stream()
                            .anyMatch(item ->
                                    !"DETERMINISTIC".equals(item.source())
                                            && !"SEMANTIC".equals(
                                            item.source()
                                    ));
                    if (unsupportedSource
                            || deterministicCount
                            != evaluation.findings().size()
                            || semanticCount
                            != completion.semantic()
                            .acceptedFindingCount()) {
                        throw new IllegalStateException(
                                "Individual semantic finding projection "
                                        + "fence was lost"
                        );
                    }
                    return improvementPlans.assembleStored(
                            findings.stream()
                                    .map(StoredPlanFinding::finding)
                                    .toList(),
                            Locale.forLanguageTag("ru")
                    );
                });
    }

    private Mono<Void> insertReviewProjection(
            ClaimedJob job,
            PersistedRowEvaluation evaluation
    ) {
        return database.sql("""
                        INSERT INTO push_row_review_projections (
                            row_evaluation_id, project_id,
                            effective_verdict, review_state,
                            review_version, updated_at
                        ) VALUES (
                            :rowEvaluationId, :projectId,
                            :effectiveVerdict, :reviewState,
                            0, :updatedAt
                        )
                        """)
                .bind(
                        "rowEvaluationId",
                        evaluation.rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind(
                        "effectiveVerdict",
                        evaluation.decision().verdict().name()
                )
                .bind(
                        "reviewState",
                        evaluation.decision().requiresHumanReview()
                                ? "PENDING"
                                : "UNREVIEWED"
                )
                .bind(
                        "updatedAt",
                        timestamp(evaluation.evaluatedAt())
                )
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Row revision review projection was not inserted"
                ));
    }

    private Mono<Void> insertFinding(
            ClaimedJob job,
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed,
            PreparedPlan prepared
    ) {
        RuleFinding finding = indexed.finding();
        UUID findingId = findingId(evaluation, indexed);
        Remediation remediation = prepared.remediation(findingId);
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_evaluation_findings (
                            id, project_id, run_id, row_id,
                            row_evaluation_id, rule_code, severity,
                            verification_status,
                            calibration_status, evidence,
                            details_json, source, rule_version,
                            remediation_status,
                            remediation_reason_code,
                            remediation_action_code,
                            remediation_target_fields,
                            remediation_guidance,
                            remediation_constraints_json,
                            requires_external_fact,
                            remediation_source,
                            remediation_validation_status,
                            remediation_definition_version,
                            created_at
                        ) VALUES (
                            :id, :projectId, :runId, :rowId,
                            :rowEvaluationId, :ruleCode, :severity,
                            :verificationStatus,
                            'NOT_APPLICABLE',
                            :evidence, :details,
                            'DETERMINISTIC', :ruleVersion,
                            :remediationStatus,
                            :remediationReasonCode,
                            :remediationActionCode,
                            :targetFields,
                            :remediationGuidance,
                            :constraints,
                            :requiresExternalFact,
                            :remediationSource,
                            :remediationValidationStatus,
                            :remediationDefinitionVersion,
                            :createdAt
                        )
                        """)
                .bind("id", findingId)
                .bind("projectId", job.projectId())
                .bind("runId", job.resource().sourceRunId())
                .bind("rowId", job.resource().sourceRowId())
                .bind(
                        "rowEvaluationId",
                        evaluation.rowEvaluationId()
                )
                .bind("ruleCode", finding.ruleCode())
                .bind("severity", finding.severity().name())
                .bind(
                        "verificationStatus",
                        finding.requiresHumanReview()
                                ? "MANUAL_REQUIRED"
                                : "NOT_REQUIRED"
                )
                .bind(
                        "evidence",
                        jsonCodec.write(finding.evidence(), "finding evidence")
                )
                .bind(
                        "details",
                        jsonCodec.write(finding.details(), "finding details")
                )
                .bind("ruleVersion", finding.ruleVersion())
                .bind(
                        "remediationStatus",
                        remediation.status().name()
                )
                .bind(
                        "targetFields",
                        jsonCodec.write(
                                remediation.targetFields(),
                                "remediation target fields"
                        )
                )
                .bind(
                        "constraints",
                        jsonCodec.write(
                                remediation.constraints(),
                                "remediation constraints"
                        )
                )
                .bind(
                        "requiresExternalFact",
                        remediation.requiresExternalFact()
                )
                .bind(
                        "remediationSource",
                        remediation.source().name()
                )
                .bind(
                        "remediationValidationStatus",
                        remediation.validationStatus().name()
                )
                .bind(
                        "remediationDefinitionVersion",
                        remediation.definitionVersion()
                )
                .bind(
                        "createdAt",
                        timestamp(evaluation.evaluatedAt())
                );
        spec = nullableText(
                spec,
                "remediationReasonCode",
                remediation.reasonCode() == null
                        ? null
                        : remediation.reasonCode().name()
        );
        spec = nullableText(
                spec,
                "remediationActionCode",
                remediation.actionCode() == null
                        ? null
                        : remediation.actionCode().name()
        );
        spec = nullableText(
                spec,
                "remediationGuidance",
                remediation.guidance()
        );
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> requireOne(
                        updated,
                        "Row revision finding was not inserted"
                ));
    }

    private Mono<Void> completeAttempt(
            ClaimedJob job,
            Completion completion
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE push_row_evaluation_attempts
                           SET status = 'COMPLETED',
                               cache_status = :cacheStatus,
                               semantic_execution_id =
                                   :semanticExecutionId,
                               failure_code = :semanticFailureCode,
                               completed_at = :completedAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND attempt_number = :attemptNumber
                           AND status = 'RUNNING'
                        """)
                .bind(
                        "cacheStatus",
                        completion.cacheStatus().name()
                )
                .bind(
                        "completedAt",
                        timestamp(completion.completedAt())
                )
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("attemptNumber", job.attemptNumber());
        spec = nullableUuid(
                spec,
                "semanticExecutionId",
                completion.semantic().latestSemanticExecutionId()
        );
        spec = nullableText(
                spec,
                "semanticFailureCode",
                completion.semantic().failureCode()
        );
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> completeEvaluation(
            ClaimedJob job,
            Completion completion,
            ImprovementPlan improvementPlan,
            long expectedVersion
    ) {
        PersistedRowEvaluation evaluation = completion.evaluation();
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'COMPLETED',
                               system_verdict = :systemVerdict,
                               quality_score = :qualityScore,
                               max_severity = :maxSeverity,
                               requires_human_review =
                                   :requiresHumanReview,
                                display_metrics_json = :displayMetrics,
                                semantic_state = :semanticState,
                                calibration_status =
                                    :calibrationStatus,
                                latest_semantic_execution_id =
                                    :latestSemanticExecutionId,
                                improvement_plan_json =
                                    :improvementPlan,
                               evaluation_fingerprint =
                                   :evaluationFingerprint,
                               cache_status = :cacheStatus,
                                attempt_count = :attemptNumber,
                                failure_code = :semanticFailureCode,
                               completed_at = :completedAt,
                               version = version + 1
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'EVALUATING'
                           AND version = :expectedVersion
                           AND NOT contributes_to_batch_verdict
                        """)
                .bind(
                        "systemVerdict",
                        evaluation.decision().verdict().name()
                )
                .bind(
                        "qualityScore",
                        evaluation.decision().softScore().total()
                )
                .bind(
                        "requiresHumanReview",
                        evaluation.decision().requiresHumanReview()
                                || completion.semantic().reviewRequired()
                )
                .bind(
                        "semanticState",
                        completion.semantic().state().name()
                )
                .bind(
                        "calibrationStatus",
                        completion.semantic()
                                .calibrationStatus().name()
                )
                .bind(
                        "displayMetrics",
                        jsonCodec.write(
                                displayMetrics(
                                        evaluation,
                                        completion.semantic()
                                ),
                                "row evaluation display metrics"
                        )
                )
                .bind(
                        "improvementPlan",
                        jsonCodec.write(
                                improvementPlan,
                                "row evaluation improvement plan"
                        )
                )
                .bind(
                        "evaluationFingerprint",
                        evaluation.evaluationFingerprint()
                )
                .bind(
                        "cacheStatus",
                        completion.cacheStatus().name()
                )
                .bind("attemptNumber", job.attemptNumber())
                .bind(
                        "completedAt",
                        timestamp(completion.completedAt())
                )
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("expectedVersion", expectedVersion);
        spec = nullableUuid(
                spec,
                "latestSemanticExecutionId",
                completion.semantic().latestSemanticExecutionId()
        );
        spec = nullableText(
                spec,
                "semanticFailureCode",
                completion.semantic().failureCode()
        );
        spec = evaluation.decision().maximumSeverity() == null
                ? spec.bindNull("maxSeverity", String.class)
                : spec.bind(
                        "maxSeverity",
                        evaluation.decision()
                                .maximumSeverity()
                                .name()
                );
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> completeJob(
            ClaimedJob job,
            Instant completedAt,
            long expectedVersion
    ) {
        return database.sql(liveLeaseStatement("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'COMPLETED',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               version = version + 1,
                               failure_code = NULL,
                               updated_at = :completedAt,
                               failed_at = NULL,
                               completed_at = :completedAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'RUNNING'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND version = :expectedVersion
                           AND attempt_count = :attemptNumber
                        """))
                .bind("completedAt", timestamp(completedAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("expectedVersion", expectedVersion)
                .bind("attemptNumber", job.attemptNumber())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> advanceRouteRow(
            ClaimedJob job,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_rows
                           SET latest_row_evaluation_id =
                                   :rowEvaluationId,
                               row_version = row_version + 1,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND run_id = :sourceRunId
                           AND id = :sourceRowId
                           AND latest_row_evaluation_id =
                               :rowEvaluationId
                           AND row_version = :expectedRowVersion
                        """)
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind(
                        "expectedRowVersion",
                        job.resource().rowVersion()
                )
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> retryAttempt(
            ClaimedJob job,
            String failureCode,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluation_attempts
                           SET status = 'RETRYABLE_FAILURE',
                               failure_code = :failureCode,
                               completed_at = :occurredAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND attempt_number = :attemptNumber
                           AND status = 'RUNNING'
                        """)
                .bind("failureCode", failureCode)
                .bind("occurredAt", timestamp(occurredAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("attemptNumber", job.attemptNumber())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> markEvaluationRetryWait(
            ClaimedJob job,
            String failureCode,
            long expectedVersion
    ) {
        return database.sql("""
                        UPDATE push_row_evaluations
                           SET failure_code = :failureCode,
                               attempt_count = :attemptNumber,
                               version = version + 1
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'EVALUATING'
                           AND version = :expectedVersion
                           AND NOT contributes_to_batch_verdict
                        """)
                .bind("failureCode", failureCode)
                .bind("attemptNumber", job.attemptNumber())
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("expectedVersion", expectedVersion)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> markJobRetryWait(
            ClaimedJob job,
            String failureCode,
            Instant failedAt,
            Instant availableAt,
            long expectedVersion
    ) {
        return database.sql(liveLeaseStatement("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'RETRY_WAIT',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               available_at = :availableAt,
                               version = version + 1,
                               failure_code = :failureCode,
                               updated_at = :failedAt,
                               failed_at = :failedAt,
                               completed_at = NULL
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'RUNNING'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND version = :expectedVersion
                           AND attempt_count = :attemptNumber
                        """))
                .bind("availableAt", timestamp(availableAt))
                .bind("failureCode", failureCode)
                .bind("failedAt", timestamp(failedAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("expectedVersion", expectedVersion)
                .bind("attemptNumber", job.attemptNumber())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> failAttempt(
            ClaimedJob job,
            String failureCode,
            Instant failedAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluation_attempts
                           SET status = 'FAILED',
                               failure_code = :failureCode,
                               completed_at = :failedAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND attempt_number = :attemptNumber
                           AND status = 'RUNNING'
                        """)
                .bind("failureCode", failureCode)
                .bind("failedAt", timestamp(failedAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("attemptNumber", job.attemptNumber())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> failEvaluation(
            ClaimedJob job,
            String failureCode,
            Instant failedAt,
            long expectedVersion
    ) {
        return database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'FAILED',
                               failure_code = :failureCode,
                               attempt_count = :attemptNumber,
                               completed_at = :failedAt,
                               version = version + 1
                         WHERE id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'EVALUATING'
                           AND version = :expectedVersion
                           AND NOT contributes_to_batch_verdict
                        """)
                .bind("failureCode", failureCode)
                .bind("attemptNumber", job.attemptNumber())
                .bind("failedAt", timestamp(failedAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("expectedVersion", expectedVersion)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private Mono<Void> failJob(
            ClaimedJob job,
            String failureCode,
            Instant failedAt,
            long expectedVersion
    ) {
        return database.sql(liveLeaseStatement("""
                        UPDATE push_row_evaluation_jobs
                           SET status = 'FAILED',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               version = version + 1,
                               failure_code = :failureCode,
                               updated_at = :failedAt,
                               failed_at = :failedAt,
                               completed_at = :failedAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND source_run_id = :sourceRunId
                           AND source_row_id = :sourceRowId
                           AND status = 'RUNNING'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                           AND version = :expectedVersion
                           AND attempt_count = :attemptNumber
                        """))
                .bind("failureCode", failureCode)
                .bind("failedAt", timestamp(failedAt))
                .bind(
                        "rowEvaluationId",
                        job.resource().rowEvaluationId()
                )
                .bind("projectId", job.projectId())
                .bind("sourceRunId", job.resource().sourceRunId())
                .bind("sourceRowId", job.resource().sourceRowId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .bind("expectedVersion", expectedVersion)
                .bind("attemptNumber", job.attemptNumber())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new FenceLostException()));
    }

    private static void validateCompletion(
            ClaimedJob job,
            Completion completion
    ) {
        PersistedRowEvaluation evaluation = completion.evaluation();
        if (!evaluation.rowId().equals(
                job.resource().sourceRowId())
                || !evaluation.originRowId().equals(
                job.resource().originRowId())
                || !evaluation.contentRevisionId().equals(
                job.contentRevisionId())
                || !evaluation.rowEvaluationId().equals(
                job.resource().rowEvaluationId())
                || evaluation.rowNumber() != job.rowNumber()
                || !evaluation.userIdHmac().equals(job.userIdHmac())
                || !evaluation.contentHash().equals(job.contentHash())
                || !evaluation.evaluatedAt().equals(
                completion.completedAt())) {
            throw new IllegalArgumentException(
                    "Row evaluation completion does not match its claim"
            );
        }
        if (job.resource().semanticCachePolicy()
                == SemanticCachePolicy.BYPASS
                && completion.cacheStatus() != CacheStatus.BYPASSED) {
            throw new IllegalArgumentException(
                    "BYPASS row evaluation must report BYPASSED cache"
            );
        }
        if (job.resource().semanticCachePolicy()
                == SemanticCachePolicy.ALLOW_REUSE
                && completion.cacheStatus() == CacheStatus.BYPASSED) {
            throw new IllegalArgumentException(
                    "ALLOW_REUSE row evaluation cannot report BYPASSED cache"
            );
        }
    }

    private static List<IndexedFinding> indexedFindings(
            PersistedRowEvaluation evaluation
    ) {
        java.util.ArrayList<IndexedFinding> indexed =
                new java.util.ArrayList<>();
        for (int index = 0;
             index < evaluation.findings().size();
             index++) {
            indexed.add(new IndexedFinding(
                    index,
                    evaluation.findings().get(index)
            ));
        }
        return List.copyOf(indexed);
    }

    private static UUID findingId(
            PersistedRowEvaluation evaluation,
            IndexedFinding indexed
    ) {
        RuleFinding finding = indexed.finding();
        return PushStableIds.forFact(
                evaluation.rowEvaluationId(),
                "finding",
                indexed.index() + ":" + finding.ruleCode()
                        + ":" + finding.ruleVersion()
        );
    }

    private static Map<String, Object> displayMetrics(
            PersistedRowEvaluation evaluation
    ) {
        return displayMetrics(evaluation, null);
    }

    private static Map<String, Object> displayMetrics(
            PersistedRowEvaluation evaluation,
            SemanticCompletion semantic
    ) {
        Map<String, Object> display = new LinkedHashMap<>();
        var measurements = evaluation.contentMeasurements();
        if (measurements.available()) {
            display.put(
                    "titleCodePoints",
                    measurements.titleCodePoints()
            );
            display.put(
                    "titleGraphemes",
                    measurements.titleGraphemes()
            );
            display.put(
                    "titleUtf8Bytes",
                    measurements.titleUtf8Bytes()
            );
            display.put(
                    "descriptionCodePoints",
                    measurements.descriptionCodePoints()
            );
            display.put(
                    "descriptionGraphemes",
                    measurements.descriptionGraphemes()
            );
            display.put(
                    "descriptionUtf8Bytes",
                    measurements.descriptionUtf8Bytes()
            );
            display.put(
                    "payloadUtf8Bytes",
                    measurements.payloadUtf8Bytes()
            );
            display.put("truncated", false);
            display.put(
                    "providerHardLimitExceeded",
                    measurements.providerHardLimitExceeded()
            );
        }
        display.put(
                "scoreDefinitionVersion",
                evaluation.decision().softScore().definitionVersion()
        );
        display.put("thresholdVersion", THRESHOLD_VERSION);
        display.put(
                "hardGatePolicyVersion",
                HARD_GATE_POLICY_VERSION
        );
        display.put(
                "dimensions",
                evaluation.decision().softScore().dimensions()
        );
        if (semantic != null && !semantic.profileEvaluations().isEmpty()) {
            Map<String, Object> effectiveWeights = new LinkedHashMap<>();
            Map<String, Object> contributions = new LinkedHashMap<>();
            semantic.profileEvaluations().forEach(result -> {
                effectiveWeights.put(
                        result.code(),
                        result.effectiveWeightPercent() == null
                                ? BigDecimal.ZERO
                                : result.effectiveWeightPercent()
                );
                contributions.put(
                        result.code(),
                        result.contribution() == null
                                ? BigDecimal.ZERO
                                : result.contribution()
                );
            });
            display.put(
                    "profileEvaluations",
                    semantic.profileEvaluations()
            );
            display.put("profileEffectiveWeights", effectiveWeights);
            display.put("profileContributions", contributions);
            display.put(
                    "profileMissingResultPolicy",
                    "EXCLUDE_AND_REWEIGHT"
            );
        }
        display.put(
                "deterministicHardGateCount",
                evaluation.decision().deterministicHardGateCount()
        );
        display.put(
                "exactContentGroupFingerprint",
                evaluation.duplicateSignal()
                        .exactContentGroupFingerprint()
        );
        display.put(
                "exactContentGroupSize",
                evaluation.duplicateSignal().exactContentGroupSize()
        );
        display.put(
                "recipientGroupFingerprint",
                evaluation.duplicateSignal()
                        .recipientGroupFingerprint()
        );
        display.put(
                "recipientGroupSize",
                evaluation.duplicateSignal().recipientGroupSize()
        );
        return display;
    }

    private Mono<Instant> databaseNow() {
        return database.sql(databaseClockStatement("""
                        SELECT clock_timestamp() AS database_now
                        """))
                .map((row, metadata) -> rowReaders.read(row)
                        .requiredInstant("database_now"))
                .one();
    }

    private static ArtifactCoordinate artifactCoordinate(
            UUID projectId,
            String locator
    ) {
        String prefix = "pushquality://projects/" + projectId
                + "/runs/";
        String separator = "/normalized/";
        if (locator == null || !locator.startsWith(prefix)) {
            throw new IllegalStateException(
                    "Stored row content artifact locator is invalid"
            );
        }
        int separatorIndex = locator.indexOf(
                separator,
                prefix.length()
        );
        if (separatorIndex < 0
                || locator.indexOf(
                separator,
                separatorIndex + separator.length()
        ) >= 0) {
            throw new IllegalStateException(
                    "Stored row content artifact locator is invalid"
            );
        }
        String run = locator.substring(
                prefix.length(),
                separatorIndex
        );
        String artifact = locator.substring(
                separatorIndex + separator.length()
        );
        if (run.contains("/")
                || run.contains("\\")
                || artifact.contains("/")
                || artifact.contains("\\")) {
            throw new IllegalStateException(
                    "Stored row content artifact locator is invalid"
            );
        }
        try {
            return new ArtifactCoordinate(
                    UUID.fromString(run),
                    UUID.fromString(artifact)
            );
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(
                    "Stored row content artifact locator is invalid",
                    error
            );
        }
    }

    private static UUID attemptId(ClaimedJob job) {
        return attemptId(
                job.resource().rowEvaluationId(),
                job.attemptNumber()
        );
    }

    private static UUID attemptId(
            UUID rowEvaluationId,
            int attemptNumber
    ) {
        return PushStableIds.forFact(
                rowEvaluationId,
                "attempt",
                Integer.toString(attemptNumber)
        );
    }

    private static Mono<Void> requireOne(
            long updated,
            String message
    ) {
        return updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(message));
    }

    private static ResponseStatusException conflict(String code) {
        return new ResponseStatusException(
                HttpStatus.CONFLICT,
                code
        );
    }

    private static ResponseStatusException gone(String code) {
        return new ResponseStatusException(HttpStatus.GONE, code);
    }

    private static ResponseStatusException preconditionFailed(
            String code
    ) {
        return new ResponseStatusException(
                HttpStatus.PRECONDITION_FAILED,
                code
        );
    }

    private static long leaseSeconds(Duration duration) {
        Objects.requireNonNull(duration, "leaseDuration");
        long seconds = duration.toSeconds();
        if (seconds < 5 || seconds > 300) {
            throw new IllegalArgumentException(
                    "leaseDuration must be between 5 seconds and 5 minutes"
            );
        }
        return seconds;
    }

    private static long retryDelaySeconds(Duration duration) {
        Objects.requireNonNull(duration, "retryDelay");
        long seconds = duration.toSeconds();
        if (seconds < 1 || seconds > 300) {
            throw new IllegalArgumentException(
                    "retryDelay must be between 1 second and 5 minutes"
            );
        }
        return seconds;
    }

    private static String bounded(
            String value,
            String field,
            int maximum
    ) {
        if (value == null
                || value.isBlank()
                || value.trim().length() > maximum
                || value.codePoints().anyMatch(
                Character::isISOControl)) {
            throw new IllegalArgumentException(
                    field + " is required and bounded"
            );
        }
        return value.trim();
    }

    private static String machineCode(String value, String field) {
        if (value == null
                || !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(
                    field + " is invalid"
            );
        }
        return value;
    }

    private static Instant latest(Instant... values) {
        Instant latest = null;
        for (Instant value : values) {
            if (value != null
                    && (latest == null || value.isAfter(latest))) {
                latest = value;
            }
        }
        return Objects.requireNonNull(latest, "timestamp");
    }

    private record StoredCommand(
            CommandType commandType,
            UUID sourceRunId,
            UUID sourceRowId,
            UUID rowEvaluationId,
            String requestFingerprint,
            long operationGeneration,
            Resource resource
    ) {
    }

    private record LockedRun(
            String status,
            String sourceState,
            Instant sourceExpiresAt,
            UUID rootRunId,
            String configFingerprint,
            String rootSourceState,
            Instant rootSourceExpiresAt
    ) {
    }

    private record LockedRow(
            UUID id,
            UUID runId,
            int rowNumber,
            UUID originRowId,
            String userIdHmac,
            String contentHash,
            UUID latestEvaluationId,
            long rowVersion,
            String sourceState,
            String contentVisibility
    ) {
    }

    private record ParentEvaluation(
            UUID id,
            UUID rootRunId,
            UUID sourceRowId,
            UUID originRowId,
            UUID contentRevisionId,
            int revisionNumber,
            RowEvaluationStatus status,
            int profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String calibrationProfileVersion,
            String recommendationPolicyVersion,
            String contentHash,
            String encryptedArtifactLocator,
            String contentVisibility,
            Instant contentRetentionDeadline,
            int lineageMaximumRevision
    ) {
    }

    private record RetryEvaluation(
            RowEvaluationStatus status,
            long version,
            int attemptCount,
            CacheStatus cacheStatus,
            Instant completedAt
    ) {
    }

    private record RetryJob(
            String status,
            int attemptCount,
            long version,
            Instant completedAt
    ) {
    }

    private record LockedWork(
            UUID rowEvaluationId,
            UUID projectId,
            UUID sourceRunId,
            UUID sourceRowId,
            String jobStatus,
            int jobAttemptCount,
            long jobVersion,
            UUID rootRunId,
            UUID originRowId,
            UUID parentRowEvaluationId,
            int revisionNumber,
            RowEvaluationStatus evaluationStatus,
            boolean contributesToBatchVerdict,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            long evaluationVersion,
            int evaluationAttemptCount,
            UUID contentRevisionId,
            UUID approvalId,
            int profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String calibrationProfileVersion,
            String recommendationPolicyVersion,
            int rowNumber,
            String userIdHmac,
            long rowVersion,
            String contentHash,
            String encryptedArtifactLocator,
            Instant retentionDeadline,
            String configFingerprint,
            String campaignType,
            String locale,
            String platformProfileVersion
    ) {

        LockedWork withJob(
                String nextStatus,
                int nextAttemptCount,
                long nextVersion
        ) {
            return new LockedWork(
                    rowEvaluationId,
                    projectId,
                    sourceRunId,
                    sourceRowId,
                    nextStatus,
                    nextAttemptCount,
                    nextVersion,
                    rootRunId,
                    originRowId,
                    parentRowEvaluationId,
                    revisionNumber,
                    evaluationStatus,
                    contributesToBatchVerdict,
                    semanticCachePolicy,
                    cacheStatus,
                    evaluationVersion,
                    evaluationAttemptCount,
                    contentRevisionId,
                    approvalId,
                    profileVersion,
                    ruleVersion,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    calibrationProfileVersion,
                    recommendationPolicyVersion,
                    rowNumber,
                    userIdHmac,
                    rowVersion,
                    contentHash,
                    encryptedArtifactLocator,
                    retentionDeadline,
                    configFingerprint,
                    campaignType,
                    locale,
                    platformProfileVersion
            );
        }
    }

    private record LockedFencedJob(
            long version,
            int attemptCount,
            String humanInitiatorId
    ) {
    }

    private record LockedFencedEvaluation(
            long version,
            RowEvaluationStatus status,
            int attemptCount,
            EvaluationMode evaluationMode
    ) {
    }

    private record IndexedFinding(int index, RuleFinding finding) {
    }

    private record ArtifactCoordinate(UUID runId, UUID artifactId) {
    }

    static final class FenceLostException
            extends RuntimeException {
    }
}
