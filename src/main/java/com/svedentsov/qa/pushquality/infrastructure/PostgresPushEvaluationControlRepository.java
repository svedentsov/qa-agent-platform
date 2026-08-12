package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationControlPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL authority for cooperative evaluation pause and resume. */
@Repository
public class PostgresPushEvaluationControlRepository
    implements PushEvaluationControlPort {

    private static final String PAUSE_REASON = "USER_PAUSE_REQUESTED";
    private static final String RESUME_REASON = "USER_RESUMED";

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluationControlRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<Void> requestPause(ControlCommand command) {
        Objects.requireNonNull(command, "command");
        Mono<Void> work = lockEvaluatingRun(command)
            .then(lockJob(command))
            .flatMap(job -> {
                if (job.pauseRequestedAt() != null
                    || "PAUSED".equals(job.status())) {
                    return Mono.empty();
                }
                if (!isPauseable(job.status())) {
                    return Mono.error(conflict("RUN_NOT_PAUSEABLE"));
                }
                return databaseNow().flatMap(occurredAt -> {
                    String resultStatus = "CLAIMED".equals(job.status())
                        ? "CLAIMED"
                        : "PAUSED";
                    return requestPause(command, job, occurredAt)
                        .then(touchRun(command, occurredAt))
                        .then(appendEvent(
                            command,
                            PAUSE_REASON,
                            job,
                            resultStatus,
                            occurredAt
                        ));
                });
            });
        return transactions.transactional(work);
    }

    @Override
    public Mono<Void> resume(ControlCommand command) {
        Objects.requireNonNull(command, "command");
        Mono<Void> work = lockEvaluatingRun(command)
            .then(lockJob(command))
            .flatMap(job -> {
                if (job.pauseRequestedAt() == null
                    && ("QUEUED".equals(job.status())
                    || "CLAIMED".equals(job.status()))) {
                    return Mono.empty();
                }
                if (!("PAUSED".equals(job.status())
                    || ("CLAIMED".equals(job.status())
                    && job.pauseRequestedAt() != null))) {
                    return Mono.error(conflict("RUN_NOT_PAUSED"));
                }
                return databaseNow().flatMap(occurredAt -> {
                    String resultStatus = "PAUSED".equals(job.status())
                        ? "QUEUED"
                        : "CLAIMED";
                    return resume(command, job, occurredAt)
                        .then(touchRun(command, occurredAt))
                        .then(appendEvent(
                            command,
                            RESUME_REASON,
                            job,
                            resultStatus,
                            occurredAt
                        ));
                });
            });
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> pauseRequested(ClaimedJob job) {
        Objects.requireNonNull(job, "job");
        return database.sql("""
                SELECT pause_requested_at IS NOT NULL AS requested
                  FROM push_evaluation_jobs
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND status = 'CLAIMED'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > clock_timestamp()
                """)
            .bind("projectId", job.projectId())
            .bind("runId", job.runId())
            .bind("leaseOwner", job.leaseOwner())
            .bind("leaseToken", job.leaseToken())
            .map((row, metadata) -> Boolean.TRUE.equals(
                row.get("requested", Boolean.class)
            ))
            .one()
            .defaultIfEmpty(false);
    }

    private Mono<Void> lockEvaluatingRun(ControlCommand command) {
        return database.sql("""
                SELECT status
                  FROM push_evaluation_runs
                 WHERE project_id = :projectId
                   AND id = :runId
                   AND deleted_at IS NULL
                 FOR UPDATE
                """)
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .map((row, metadata) -> RunStatus.valueOf(
                row.get("status", String.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(conflict("RUN_NOT_FOUND")))
            .flatMap(status -> status == RunStatus.EVALUATING
                ? Mono.empty()
                : Mono.error(conflict("RUN_NOT_PAUSEABLE")));
    }

    private Mono<LockedJob> lockJob(ControlCommand command) {
        return database.sql("""
                SELECT status, checkpoint_row_number, pause_requested_at
                  FROM push_evaluation_jobs
                 WHERE project_id = :projectId
                   AND run_id = :runId
                 FOR UPDATE
                """)
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .map((row, metadata) -> new LockedJob(
                row.get("status", String.class),
                number(row.get("checkpoint_row_number")),
                nullableInstant(row.get("pause_requested_at"))
            ))
            .one()
            .switchIfEmpty(Mono.error(conflict("RUN_JOB_NOT_FOUND")));
    }

    private Mono<Void> requestPause(
        ControlCommand command,
        LockedJob job,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_evaluation_jobs
                   SET status = CASE
                           WHEN status IN ('QUEUED', 'RETRY_WAIT')
                           THEN 'PAUSED'
                           ELSE status
                       END,
                       pause_requested_at = :occurredAt,
                       next_attempt_at = CASE
                           WHEN status IN ('QUEUED', 'RETRY_WAIT')
                           THEN :occurredAt
                           ELSE next_attempt_at
                       END,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND status = :previousStatus
                   AND pause_requested_at IS NULL
                """)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .bind("previousStatus", job.status())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "Push Quality pause request lost its job lock"
            )));
    }

    private Mono<Void> resume(
        ControlCommand command,
        LockedJob job,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_evaluation_jobs
                   SET status = CASE
                           WHEN status = 'PAUSED' THEN 'QUEUED'
                           ELSE status
                       END,
                       pause_requested_at = NULL,
                       attempt_count = CASE
                           WHEN status = 'PAUSED' THEN 0
                           ELSE attempt_count
                       END,
                       next_attempt_at = :occurredAt,
                       failure_code = CASE
                           WHEN status = 'PAUSED' THEN NULL
                           ELSE failure_code
                       END,
                       updated_at = :occurredAt
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND status = :previousStatus
                   AND pause_requested_at IS NOT NULL
                """)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .bind("previousStatus", job.status())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "Push Quality resume lost its job lock"
            )));
    }

    private Mono<Void> touchRun(
        ControlCommand command,
        Instant occurredAt
    ) {
        return database.sql("""
                UPDATE push_evaluation_runs
                   SET updated_at = :occurredAt,
                       version = version + 1
                 WHERE project_id = :projectId
                   AND id = :runId
                   AND status = 'EVALUATING'
                """)
            .bind("occurredAt", timestamp(occurredAt))
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "Push Quality pause control lost its run lock"
            )));
    }

    private Mono<Void> appendEvent(
        ControlCommand command,
        String reasonCode,
        LockedJob job,
        String resultJobStatus,
        Instant occurredAt
    ) {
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
                    'EVALUATING', 'EVALUATING', :reasonCode,
                    :actorId, :occurredAt,
                    jsonb_build_object(
                        'jobPreviousStatus', :previousJobStatus,
                        'jobResultStatus', :resultJobStatus,
                        'checkpointRowNumber', :checkpointRowNumber
                    )
                )
                """)
            .bind("eventId", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("runId", command.runId())
            .bind("reasonCode", reasonCode)
            .bind("actorId", command.actorId())
            .bind("occurredAt", timestamp(occurredAt))
            .bind("previousJobStatus", job.status())
            .bind("resultJobStatus", resultJobStatus)
            .bind("checkpointRowNumber", job.checkpointRowNumber())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "Push Quality pause control event was not appended"
            )));
    }

    private Mono<Instant> databaseNow() {
        return database.sql("SELECT clock_timestamp() AS occurred_at")
            .map((row, metadata) -> instant(row.get("occurred_at")))
            .one();
    }

    private static boolean isPauseable(String status) {
        return "QUEUED".equals(status)
            || "RETRY_WAIT".equals(status)
            || "CLAIMED".equals(status);
    }

    private static ResponseStatusException conflict(String code) {
        return new ResponseStatusException(HttpStatus.CONFLICT, code);
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required job checkpoint is missing");
    }

    private static Instant instant(Object value) {
        Instant result = nullableInstant(value);
        if (result == null) {
            throw new IllegalStateException("Required database timestamp is missing");
        }
        return result;
    }

    private static Instant nullableInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException("Unsupported database timestamp");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record LockedJob(
        String status,
        int checkpointRowNumber,
        Instant pauseRequestedAt
    ) {
    }
}
