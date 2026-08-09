package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.worker.PushEvaluationWorkPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationStateMachine;
import com.svedentsov.qa.pushquality.domain.PushEvaluationStateMachine.Event;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.StageOutcome;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL-backed fenced queue and auditable lifecycle transition store.
 */
@Repository
public class PostgresPushEvaluationWorkRepository implements PushEvaluationWorkPort {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;
    private final PushEvaluationStateMachine stateMachine = new PushEvaluationStateMachine();

    public PostgresPushEvaluationWorkRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<ClaimedJob> claimNext(
            String leaseOwner,
            Instant now,
            Duration leaseDuration
    ) {
        String owner = bounded(leaseOwner, "leaseOwner", 160);
        Objects.requireNonNull(now, "now");
        long leaseSeconds = leaseSeconds(leaseDuration);
        return database.sql("""
                        WITH candidate AS (
                            SELECT job.run_id
                              FROM push_evaluation_jobs job
                              JOIN push_evaluation_runs run
                                ON run.id = job.run_id
                               AND run.project_id = job.project_id
                             WHERE run.started_at IS NOT NULL
                               AND run.status IN ('VALIDATING', 'EVALUATING', 'AGGREGATING')
                               AND (
                                    (job.status IN ('QUEUED', 'RETRY_WAIT')
                                        AND job.next_attempt_at <= clock_timestamp())
                                    OR
                                    (job.status = 'CLAIMED'
                                        AND job.lease_expires_at <= clock_timestamp())
                               )
                             ORDER BY job.next_attempt_at, job.created_at, job.run_id
                             FOR UPDATE OF job SKIP LOCKED
                             LIMIT 1
                        )
                        UPDATE push_evaluation_jobs job
                           SET status = 'CLAIMED',
                               lease_owner = :leaseOwner,
                               lease_token = gen_random_uuid(),
                               lease_expires_at = clock_timestamp()
                                   + (:leaseSeconds * interval '1 second'),
                               attempt_count = job.attempt_count + 1,
                               failure_code = NULL,
                               updated_at = clock_timestamp()
                          FROM candidate, push_evaluation_runs run
                         WHERE job.run_id = candidate.run_id
                           AND run.id = job.run_id
                        RETURNING job.run_id, job.project_id, run.status AS run_status,
                                  job.checkpoint_row_number, job.attempt_count,
                                  job.lease_owner, job.lease_token, job.lease_expires_at,
                                  run.profile_version, run.started_at
                """)
                .bind("leaseOwner", owner)
                .bind("leaseSeconds", leaseSeconds)
                .map((row, metadata) -> new ClaimedJob(
                        row.get("run_id", UUID.class),
                        row.get("project_id", UUID.class),
                        RunStatus.valueOf(row.get("run_status", String.class)),
                        number(row.get("checkpoint_row_number")),
                        number(row.get("attempt_count")),
                        row.get("lease_owner", String.class),
                        row.get("lease_token", UUID.class),
                        instant(row.get("lease_expires_at")),
                        number(row.get("profile_version")),
                        instant(row.get("started_at"))
                ))
                .one();
    }

    @Override
    public Mono<com.svedentsov.qa.pushquality.application
            .PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return database.sql("""
                        WITH observed AS MATERIALIZED (
                            SELECT clock_timestamp() AS now
                        ), eligible AS (
                            SELECT CASE
                                       WHEN job.status = 'CLAIMED'
                                           THEN job.lease_expires_at
                                       ELSE GREATEST(
                                           job.created_at,
                                           job.next_attempt_at
                                       )
                                   END AS ready_at
                              FROM push_evaluation_jobs job
                              JOIN push_evaluation_runs run
                                ON run.id = job.run_id
                               AND run.project_id = job.project_id
                              CROSS JOIN observed
                             WHERE run.started_at IS NOT NULL
                               AND run.status IN (
                                   'VALIDATING',
                                   'EVALUATING',
                                   'AGGREGATING'
                               )
                               AND (
                                   (
                                       job.status IN ('QUEUED', 'RETRY_WAIT')
                                       AND job.next_attempt_at <= observed.now
                                   )
                                   OR (
                                       job.status = 'CLAIMED'
                                       AND job.lease_expires_at <= observed.now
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
    public Mono<Instant> databaseTime() {
        return database.sql(
                        "SELECT clock_timestamp() AS database_time"
                )
                .map((row, metadata) ->
                        instant(row.get("database_time")))
                .one();
    }

    @Override
    public Mono<Boolean> renewLease(
            ClaimedJob job,
            Instant now,
            Duration leaseDuration
    ) {
        Objects.requireNonNull(now, "now");
        long seconds = leaseSeconds(leaseDuration);
        // One fenced UPDATE avoids taking the run-row lock. It can wait only
        // for the short job-row promotion fence, never for batch preparation.
        return database.sql("""
                        UPDATE push_evaluation_jobs job
                           SET lease_expires_at = GREATEST(
                                   job.lease_expires_at,
                                   clock_timestamp()
                                       + (:leaseSeconds * interval '1 second')
                               ),
                               updated_at = GREATEST(
                                   job.updated_at,
                                   clock_timestamp()
                               )
                          FROM push_evaluation_runs run
                         WHERE run.id = job.run_id
                           AND run.project_id = job.project_id
                           AND run.status = :runStatus
                           AND job.run_id = :runId
                           AND job.project_id = :projectId
                           AND job.status = 'CLAIMED'
                           AND job.lease_owner = :leaseOwner
                           AND job.lease_token = :leaseToken
                           AND job.lease_expires_at > clock_timestamp()
                        """)
                .bind("leaseSeconds", seconds)
                .bind("runStatus", job.runStatus().name())
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> advance(
            ClaimedJob job,
            StageOutcome outcome,
            RunStatus nextStatus,
            Instant occurredAt
    ) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        stateMachine.requireTransition(job.runStatus(), nextStatus);
        RunStatus expected = stateMachine.next(job.runStatus(), Event.STAGE_SUCCEEDED);
        if (nextStatus != expected) {
            return Mono.error(new IllegalStateException(
                    "Worker cannot skip Push Quality stages"
            ));
        }
        Mono<Boolean> work = lockRunStatus(job.runId(), job.projectId())
                .flatMap(current -> {
                    if (current != job.runStatus()) {
                        return Mono.error(new IllegalStateException(
                                "Push Quality run changed while the stage was executing"
                        ));
                    }
                    return lockClaim(job)
                            .flatMap(claimed -> claimed
                                    ? Mono.just(current)
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality worker lease was lost"
                                    )));
                })
                .flatMap(ignored -> databaseNow())
                .flatMap(transitionedAt ->
                        updateRunForSuccess(job, outcome, nextStatus, transitionedAt)
                            .flatMap(updated -> updated == 1
                                    ? appendEvent(
                                            job,
                                            job.runStatus(),
                                            nextStatus,
                                            outcome.reasonCode(),
                                            outcome,
                                            transitionedAt
                                    )
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality run stage update was fenced"
                                    )))
                            .then(enqueueAgentOpsPublication(
                                    job,
                                    nextStatus,
                                    transitionedAt
                            ))
                            .then(updateJobForSuccess(
                                    job,
                                    outcome,
                                    nextStatus,
                                    transitionedAt
                            ))
                            .flatMap(updated -> updated == 1
                                    ? Mono.just(true)
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality job stage update was fenced"
                                    ))));
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> retry(
            ClaimedJob job,
            String failureCode,
            Duration retryDelay
    ) {
        String code = boundedCode(failureCode);
        long delaySeconds = retryDelaySeconds(retryDelay);
        Mono<Boolean> work = lockRunStatus(job.runId(), job.projectId())
                .flatMap(current -> {
                    if (current != job.runStatus()) {
                        return Mono.just(false);
                    }
                    return database.sql("""
                        UPDATE push_evaluation_jobs
                           SET status = 'RETRY_WAIT',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               next_attempt_at = clock_timestamp()
                                   + (:retryDelaySeconds * interval '1 second'),
                               failure_code = :failureCode,
                               updated_at = clock_timestamp()
                         WHERE run_id = :runId
                           AND project_id = :projectId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                            .bind("retryDelaySeconds", delaySeconds)
                            .bind("failureCode", code)
                            .bind("runId", job.runId())
                            .bind("projectId", job.projectId())
                            .bind("leaseOwner", job.leaseOwner())
                            .bind("leaseToken", job.leaseToken())
                            .fetch()
                            .rowsUpdated()
                            .map(updated -> updated == 1);
                });
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> fail(ClaimedJob job, String failureCode, Instant occurredAt) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        String code = boundedCode(failureCode);
        RunStatus failed = stateMachine.next(job.runStatus(), Event.TERMINAL_FAILURE);
        Mono<Boolean> work = lockRunStatus(job.runId(), job.projectId())
                .flatMap(current -> {
                    if (current != job.runStatus()) {
                        return Mono.error(new IllegalStateException(
                                "Push Quality run changed while the stage was executing"
                        ));
                    }
                    return lockClaim(job)
                            .flatMap(claimed -> claimed
                                    ? Mono.just(current)
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality worker lease was lost"
                                    )));
                })
                .flatMap(ignored -> databaseNow())
                .flatMap(transitionedAt -> database.sql("""
                                    UPDATE push_evaluation_runs
                                       SET status = 'FAILED',
                                           failure_code = :failureCode,
                                           completed_at = :occurredAt,
                                           source_state = CASE
                                               WHEN retention_deadline IS NOT NULL
                                                   AND retention_deadline <= :occurredAt
                                                   THEN 'EXPIRED'
                                               ELSE source_state
                                           END,
                                           source_expires_at =
                                               GREATEST(
                                                   :occurredAt,
                                                   LEAST(
                                                       :occurredAt + interval '7 days',
                                                       COALESCE(
                                                           retention_deadline,
                                                           :occurredAt + interval '7 days'
                                                       )
                                                   )
                                               ),
                                           metadata_expires_at =
                                               :occurredAt + interval '365 days',
                                           retention_deadline =
                                               LEAST(
                                                   COALESCE(
                                                       retention_deadline,
                                                       :occurredAt + interval '7 days'
                                                   ),
                                                   :occurredAt + interval '7 days'
                                               ),
                                           updated_at = :occurredAt,
                                           version = version + 1
                                     WHERE id = :runId
                                       AND project_id = :projectId
                                       AND status = :expectedStatus
                                    """)
                            .bind("failureCode", code)
                            .bind("occurredAt", timestamp(transitionedAt))
                            .bind("runId", job.runId())
                            .bind("projectId", job.projectId())
                            .bind("expectedStatus", job.runStatus().name())
                            .fetch()
                            .rowsUpdated()
                            .flatMap(updated -> updated == 1
                                    ? appendEvent(
                                            job,
                                            job.runStatus(),
                                            failed,
                                            code,
                                            null,
                                            transitionedAt
                                    )
                                            : Mono.error(new IllegalStateException(
                                                    "Push Quality terminal failure update was fenced"
                                            )))
                            .then(failActiveRowEvaluations(
                                    job,
                                    code,
                                    transitionedAt
                            ))
                            .then(database.sql("""
                                            UPDATE push_evaluation_jobs
                                               SET status = 'FAILED',
                                                   failure_code = :failureCode,
                                                   lease_owner = NULL,
                                                   lease_token = NULL,
                                                   lease_expires_at = NULL,
                                                   updated_at = :transitionedAt
                                             WHERE run_id = :runId
                                               AND project_id = :projectId
                                               AND status = 'CLAIMED'
                                               AND lease_owner = :leaseOwner
                                               AND lease_token = :leaseToken
                                               AND lease_expires_at > clock_timestamp()
                                            """)
                                    .bind("failureCode", code)
                                    .bind("transitionedAt", timestamp(transitionedAt))
                                    .bind("runId", job.runId())
                                    .bind("projectId", job.projectId())
                                    .bind("leaseOwner", job.leaseOwner())
                                    .bind("leaseToken", job.leaseToken())
                                    .fetch()
                                    .rowsUpdated())
                            .flatMap(updated -> updated == 1
                                    ? Mono.just(true)
                                    : Mono.error(new IllegalStateException(
                                            "Push Quality terminal job update was fenced"
                                    ))));
        return transactions.transactional(work);
    }

    private Mono<Void> failActiveRowEvaluations(
            ClaimedJob job,
            String failureCode,
            Instant transitionedAt
    ) {
        return database.sql("""
                        UPDATE push_row_evaluations
                           SET status = 'FAILED',
                               semantic_state = CASE
                                   WHEN semantic_state IN ('QUEUED', 'RUNNING')
                                       THEN 'FAILED'
                                   ELSE semantic_state
                               END,
                               failure_code = COALESCE(
                                   failure_code,
                                   :failureCode
                               ),
                               completed_at = COALESCE(
                                   completed_at,
                                   :transitionedAt
                               ),
                               version = version + 1
                         WHERE project_id = :projectId
                           AND source_run_id = :runId
                           AND status IN (
                               'QUEUED', 'VALIDATING',
                               'EVALUATING', 'AGGREGATING'
                           )
                        """)
                .bind("failureCode", failureCode)
                .bind("transitionedAt", timestamp(transitionedAt))
                .bind("projectId", job.projectId())
                .bind("runId", job.runId())
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Instant> databaseNow() {
        return database.sql("SELECT clock_timestamp() AS transition_time")
                .map((row, metadata) -> instant(row.get("transition_time")))
                .one();
    }

    private Mono<Boolean> lockClaim(ClaimedJob job) {
        return database.sql("""
                        SELECT 1 AS matching
                          FROM push_evaluation_jobs
                         WHERE run_id = :runId
                           AND project_id = :projectId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                         FOR UPDATE
                        """)
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .map((row, metadata) -> true)
                .one()
                .defaultIfEmpty(false);
    }

    private Mono<RunStatus> lockRunStatus(UUID runId, UUID projectId) {
        return database.sql("""
                        SELECT status
                          FROM push_evaluation_runs
                         WHERE id = :runId
                           AND project_id = :projectId
                         FOR UPDATE
                        """)
                .bind("runId", runId)
                .bind("projectId", projectId)
                .map((row, metadata) -> RunStatus.valueOf(row.get("status", String.class)))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Push Quality run disappeared"
                )));
    }

    private Mono<Long> updateRunForSuccess(
            ClaimedJob job,
            StageOutcome outcome,
            RunStatus nextStatus,
            Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE push_evaluation_runs
                           SET status = :nextStatus,
                               progress = :progress,
                               total_rows = :totalRows,
                               processed_rows = :processedRows,
                               partial_failure_count = :partialFailureCount,
                               total_score = COALESCE(:totalScore, total_score),
                                verdict = COALESCE(:verdict, verdict),
                                decision_version = CASE
                                    WHEN :terminal THEN decision_version + 1
                                    ELSE decision_version
                                END,
                               completed_at = CASE
                                   WHEN :terminal THEN :occurredAt
                                   ELSE completed_at
                               END,
                               source_state = CASE
                                   WHEN :terminal
                                       AND retention_deadline IS NOT NULL
                                       AND retention_deadline <= :occurredAt
                                       THEN 'EXPIRED'
                                   ELSE source_state
                               END,
                               source_expires_at = CASE
                                   WHEN :terminal
                                       THEN GREATEST(
                                           :occurredAt,
                                           LEAST(
                                               :occurredAt + interval '7 days',
                                               COALESCE(
                                                   retention_deadline,
                                                   :occurredAt + interval '7 days'
                                               )
                                           )
                                       )
                                   ELSE source_expires_at
                               END,
                               metadata_expires_at = CASE
                                   WHEN :terminal
                                       THEN :occurredAt + interval '365 days'
                                   ELSE metadata_expires_at
                               END,
                               retention_deadline = CASE
                                   WHEN :terminal
                                       THEN LEAST(
                                           COALESCE(
                                               retention_deadline,
                                               :occurredAt + interval '7 days'
                                           ),
                                           :occurredAt + interval '7 days'
                                       )
                                   ELSE retention_deadline
                               END,
                               failure_code = NULL,
                               updated_at = :occurredAt,
                               version = version + 1
                         WHERE id = :runId
                           AND project_id = :projectId
                           AND status = :expectedStatus
                        """)
                .bind("nextStatus", nextStatus.name())
                .bind("progress", progress(nextStatus))
                .bind("totalRows", outcome.totalRows())
                .bind("processedRows", outcome.processedRows())
                .bind("partialFailureCount", outcome.partialFailureCount())
                .bind("terminal", stateMachine.terminal(nextStatus))
                .bind("occurredAt", timestamp(occurredAt))
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("expectedStatus", job.runStatus().name());
        spec = outcome.totalScore() == null
                ? spec.bindNull("totalScore", Double.class)
                : spec.bind("totalScore", outcome.totalScore());
        spec = outcome.verdict() == null
                ? spec.bindNull("verdict", String.class)
                : spec.bind("verdict", outcome.verdict());
        return spec.fetch().rowsUpdated();
    }

    private Mono<Void> enqueueAgentOpsPublication(
            ClaimedJob job,
            RunStatus nextStatus,
            Instant transitionedAt
    ) {
        if (nextStatus != RunStatus.COMPLETED) {
            return Mono.empty();
        }
        return database.sql("""
                        INSERT INTO push_agentops_publication_outbox (
                            id,
                            project_id,
                            run_id,
                            publication_type,
                            status,
                            next_attempt_at,
                            created_at,
                            updated_at,
                            metadata_expires_at
                        )
                        SELECT
                            gen_random_uuid(),
                            run.project_id,
                            run.id,
                            'COMPLETED_BATCH_SCORECARD',
                            'PENDING',
                            :transitionedAt,
                            :transitionedAt,
                            :transitionedAt,
                            run.metadata_expires_at
                        FROM push_evaluation_runs run
                        WHERE run.id = :runId
                          AND run.project_id = :projectId
                          AND run.status = 'COMPLETED'
                          AND run.total_score IS NOT NULL
                          AND run.verdict IS NOT NULL
                          AND run.decision_version > 0
                          AND run.completed_at = :transitionedAt
                        ON CONFLICT (run_id) DO NOTHING
                        """)
                .bind("transitionedAt", timestamp(transitionedAt))
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> {
                    if (updated != 1) {
                        return Mono.error(new IllegalStateException(
                                "Push AgentOps publication was not enqueued"
                        ));
                    }
                    return Mono.<Void>empty();
                });
    }

    private Mono<Long> updateJobForSuccess(
            ClaimedJob job,
            StageOutcome outcome,
            RunStatus nextStatus,
            Instant transitionedAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_jobs
                           SET status = :jobStatus,
                               checkpoint_row_number = CASE
                                   WHEN :terminal THEN :checkpoint
                                   ELSE 0
                               END,
                               attempt_count = CASE
                                   WHEN :terminal THEN attempt_count
                                   ELSE 0
                               END,
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               next_attempt_at = :transitionedAt,
                               failure_code = NULL,
                               updated_at = :transitionedAt
                         WHERE run_id = :runId
                           AND project_id = :projectId
                           AND status = 'CLAIMED'
                           AND lease_owner = :leaseOwner
                           AND lease_token = :leaseToken
                           AND lease_expires_at > clock_timestamp()
                        """)
                .bind("jobStatus", stateMachine.terminal(nextStatus) ? "COMPLETED" : "QUEUED")
                .bind("terminal", stateMachine.terminal(nextStatus))
                .bind("checkpoint", outcome.checkpointRowNumber())
                .bind("transitionedAt", timestamp(transitionedAt))
                .bind("runId", job.runId())
                .bind("projectId", job.projectId())
                .bind("leaseOwner", job.leaseOwner())
                .bind("leaseToken", job.leaseToken())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> appendEvent(
            ClaimedJob job,
            RunStatus previous,
            RunStatus next,
            String reasonCode,
            StageOutcome outcome,
            Instant occurredAt
    ) {
        String metadata = outcome == null ? "{}" : json(outcome.metadata());
        return database.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :runId,
                            (SELECT COALESCE(max(sequence_number), 0) + 1
                               FROM push_evaluation_state_events
                              WHERE run_id = :runId),
                            :previousStatus, :newStatus, :reasonCode,
                            :actorId, :occurredAt, CAST(:metadata AS jsonb)
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", job.projectId())
                .bind("runId", job.runId())
                .bind("previousStatus", previous.name())
                .bind("newStatus", next.name())
                .bind("reasonCode", boundedCode(reasonCode))
                .bind("actorId", job.leaseOwner())
                .bind("occurredAt", timestamp(occurredAt))
                .bind("metadata", metadata)
                .fetch()
                .rowsUpdated();
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize worker metadata", exception);
        }
    }

    private static double progress(RunStatus status) {
        return switch (status) {
            case VALIDATING -> 0.0;
            case EVALUATING -> 0.1;
            case AGGREGATING -> 0.9;
            case COMPLETED -> 1.0;
            default -> throw new IllegalArgumentException("Unsupported successful status " + status);
        };
    }

    private static String boundedCode(String value) {
        return bounded(value, "failureCode", 80).toUpperCase();
    }

    private static long leaseSeconds(Duration leaseDuration) {
        if (leaseDuration == null) {
            throw new IllegalArgumentException("leaseDuration is required");
        }
        long seconds = leaseDuration.toSeconds();
        if (seconds < 5 || seconds > 300) {
            throw new IllegalArgumentException(
                    "leaseDuration must be between 5 seconds and 5 minutes"
            );
        }
        return seconds;
    }

    private static long retryDelaySeconds(Duration retryDelay) {
        if (retryDelay == null) {
            throw new IllegalArgumentException("retryDelay is required");
        }
        long seconds = retryDelay.toSeconds();
        if (seconds < 1 || seconds > 300) {
            throw new IllegalArgumentException(
                    "retryDelay must be between 1 second and 5 minutes"
            );
        }
        return seconds;
    }

    private static String bounded(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(name + " is required and bounded");
        }
        return value.trim();
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required Push Quality worker counter is missing");
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(
                "Required Push Quality worker counter is missing"
        );
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException("Required Push Quality worker timestamp is missing");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
