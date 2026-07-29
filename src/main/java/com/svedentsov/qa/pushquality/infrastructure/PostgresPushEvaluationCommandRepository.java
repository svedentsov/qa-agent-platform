package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationCommandPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationCommandPort.DeleteTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.DeleteRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.Disposition;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.RetryTechnicalFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushOperationContracts.framedFingerprint;

/**
 * PostgreSQL command boundary. Every mutating path locks the run before its job.
 */
@Repository
public class PostgresPushEvaluationCommandRepository
        implements PushEvaluationCommandPort {

    private static final String DRAFT_EXPIRED = "DRAFT_EXPIRED";
    private static final String RUN_NOT_FOUND = "Evaluation run not found";
    private static final String USER_DELETED = "USER_DELETED";

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluationCommandRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Mono<DeleteTarget> findDeleteTarget(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return database.sql("""
                        SELECT id, project_id, profile_version
                          FROM push_evaluation_runs
                         WHERE id = :runId
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> new DeleteTarget(
                        row.get("id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("profile_version", Integer.class)
                ))
                .one();
    }

    @Override
    public Mono<CommandResult> cancel(CancelRun command) {
        Objects.requireNonNull(command, "command");
        String idempotencyHash = deterministicHash(
                CommandType.CANCEL,
                command.projectId(),
                command.runId()
        );
        Mono<CommandResult> work = lockRun(command.projectId(), command.runId())
                .switchIfEmpty(Mono.error(new NotFoundException(RUN_NOT_FOUND)))
                .flatMap(run -> findLedger(
                                command.projectId(),
                                command.runId(),
                                CommandType.CANCEL,
                                idempotencyHash
                        )
                        .map(PostgresPushEvaluationCommandRepository::replayed)
                        .switchIfEmpty(cancelLocked(command, run, idempotencyHash)));
        return transactions.transactional(work);
    }

    @Override
    public Mono<CommandResult> expireDraft(ExpireDraft command) {
        Objects.requireNonNull(command, "command");
        String idempotencyHash = deterministicHash(
                CommandType.DRAFT_EXPIRE,
                command.projectId(),
                command.runId()
        );
        Mono<CommandResult> work = lockRun(command.projectId(), command.runId())
                .switchIfEmpty(Mono.error(new NotFoundException(RUN_NOT_FOUND)))
                .flatMap(run -> findLedger(
                                command.projectId(),
                                command.runId(),
                                CommandType.DRAFT_EXPIRE,
                                idempotencyHash
                        )
                        .map(PostgresPushEvaluationCommandRepository::replayed)
                        .switchIfEmpty(databaseNow().flatMap(admissionTime ->
                                expireLocked(
                                        command,
                                        run,
                                        idempotencyHash,
                                        admissionTime
                                ))));
        return transactions.transactional(work);
    }

    @Override
    public Mono<CommandResult> delete(DeleteRun command) {
        Objects.requireNonNull(command, "command");
        String idempotencyHash = deterministicHash(
                CommandType.DELETE,
                command.projectId(),
                command.runId()
        );
        Mono<CommandResult> work = findLedger(
                        command.projectId(),
                        command.runId(),
                        CommandType.DELETE,
                        idempotencyHash
                )
                .map(PostgresPushEvaluationCommandRepository::replayed)
                .switchIfEmpty(lockRun(
                                command.projectId(),
                                command.runId()
                        )
                        .switchIfEmpty(Mono.error(
                                new NotFoundException(RUN_NOT_FOUND)
                        ))
                        .flatMap(run -> deleteLocked(
                                command,
                                run,
                                idempotencyHash
                        )));
        return transactions.transactional(work);
    }

    @Override
    public Mono<CommandResult> retryTechnicalFailure(RetryTechnicalFailure command) {
        Objects.requireNonNull(command, "command");
        Mono<CommandResult> work = lockRun(command.projectId(), command.runId())
                .switchIfEmpty(Mono.error(new NotFoundException(RUN_NOT_FOUND)))
                .flatMap(run -> findLedger(
                                command.projectId(),
                                command.runId(),
                                CommandType.TECHNICAL_RETRY,
                                command.idempotencyKeyHash()
                        )
                        // Ledger replay precedes current-state validation. The same
                        // key therefore remains replayable after the job advances.
                        .map(PostgresPushEvaluationCommandRepository::replayed)
                        .switchIfEmpty(retryLocked(command, run)));
        return transactions.transactional(work);
    }

    private Mono<CommandResult> cancelLocked(
            CancelRun command,
            LockedRun run,
            String idempotencyHash
    ) {
        if (run.status() == RunStatus.CANCELLED) {
            return lockOptionalJob(command.projectId(), command.runId())
                    .map(job -> replayedCancellation(command, run, job));
        }
        requireNotTerminal(run.status());
        if (!cancellable(run.status())) {
            return Mono.error(conflict("RUN_NOT_CANCELLABLE"));
        }
        return lockOptionalJob(command.projectId(), command.runId())
                .flatMap(job -> {
                    validateCancellationJob(run, job);
                    return databaseNow().flatMap(admissionTime ->
                            updateCancelledRun(
                                            command.projectId(),
                                            command.runId(),
                                            run.status(),
                                            command.reasonCode(),
                                            admissionTime
                                    )
                                    .then(cancelJob(
                                            command.projectId(),
                                            command.runId(),
                                            job,
                                            command.reasonCode(),
                                            admissionTime
                                    ))
                                    .then(revokeApproval(
                                            run.semanticApprovalId(),
                                            command.reasonCode(),
                                            admissionTime
                                    ))
                                    .then(appendStateEvent(
                                            command.projectId(),
                                            command.runId(),
                                            run.status(),
                                            RunStatus.CANCELLED,
                                            command.reasonCode(),
                                            command.actorId(),
                                            admissionTime,
                                            run.startedAt() != null,
                                            job
                                    ))
                                    .then(insertLedger(
                                            command.projectId(),
                                            command.runId(),
                                            CommandType.CANCEL,
                                            idempotencyHash,
                                            command.actorId(),
                                            command.reasonCode(),
                                            run.status(),
                                            RunStatus.CANCELLED,
                                            job,
                                             job.map(value -> new LockedJob(
                                                     "CANCELLED",
                                                     value.checkpointRowNumber()
                                             )),
                                             0L,
                                             framedFingerprint(
                                                     "push-run-cancel-v1",
                                                     command.projectId().toString(),
                                                     command.runId().toString(),
                                                     command.reasonCode()
                                             ),
                                             admissionTime
                                     ))
                                    .thenReturn(result(
                                            command.projectId(),
                                            command.runId(),
                                            CommandType.CANCEL,
                                            RunStatus.CANCELLED,
                                            job.map(value -> new LockedJob(
                                                    "CANCELLED",
                                                    value.checkpointRowNumber()
                                            )),
                                            command.reasonCode(),
                                            admissionTime,
                                            Disposition.APPLIED
                                    )));
                });
    }

    private Mono<CommandResult> expireLocked(
            ExpireDraft command,
            LockedRun run,
            String idempotencyHash,
            Instant admissionTime
    ) {
        if (run.status() == RunStatus.CANCELLED && DRAFT_EXPIRED.equals(run.failureCode())) {
            return Mono.just(new CommandResult(
                    command.projectId(),
                    command.runId(),
                    CommandType.DRAFT_EXPIRE,
                    RunStatus.CANCELLED,
                    null,
                    null,
                    DRAFT_EXPIRED,
                    run.completedAt() == null ? admissionTime : run.completedAt(),
                    Disposition.REPLAYED
            ));
        }
        if (run.status() != RunStatus.UPLOADED || run.startedAt() != null) {
            if (terminal(run.status())) {
                return Mono.error(conflict("RUN_TERMINAL"));
            }
            return Mono.error(conflict("DRAFT_ALREADY_STARTED"));
        }
        if (run.retentionDeadline() == null
                || admissionTime.isBefore(run.retentionDeadline())) {
            return Mono.error(conflict("DRAFT_RETENTION_NOT_DUE"));
        }
        return lockOptionalJob(command.projectId(), command.runId())
                .flatMap(job -> {
                    if (job.isPresent()) {
                        return Mono.error(new IllegalStateException(
                                "Never-started Push Quality draft unexpectedly has a worker job"
                        ));
                    }
                    return countPersistedResults(command.projectId(), command.runId())
                            .flatMap(count -> count == 0
                                    ? expireWithoutEvaluation(
                                            command,
                                            run,
                                            idempotencyHash,
                                            admissionTime
                                    )
                                    : Mono.error(new IllegalStateException(
                                            "Never-started Push Quality draft unexpectedly has results"
                                    )));
                });
    }

    private Mono<CommandResult> expireWithoutEvaluation(
            ExpireDraft command,
            LockedRun run,
            String idempotencyHash,
            Instant admissionTime
    ) {
        return updateExpiredDraft(
                        command.projectId(),
                        command.runId(),
                        admissionTime
                )
                .then(appendStateEvent(
                        command.projectId(),
                        command.runId(),
                        RunStatus.UPLOADED,
                        RunStatus.CANCELLED,
                        DRAFT_EXPIRED,
                        command.actorId(),
                        admissionTime,
                        false,
                        Optional.empty()
                ))
                .then(insertLedger(
                        command.projectId(),
                        command.runId(),
                        CommandType.DRAFT_EXPIRE,
                        idempotencyHash,
                        command.actorId(),
                        DRAFT_EXPIRED,
                        RunStatus.UPLOADED,
                        RunStatus.CANCELLED,
                         Optional.empty(),
                         Optional.empty(),
                         0L,
                         framedFingerprint(
                                 "push-run-draft-expire-v1",
                                 command.projectId().toString(),
                                 command.runId().toString(),
                                 DRAFT_EXPIRED
                         ),
                         admissionTime
                 ))
                .thenReturn(new CommandResult(
                        command.projectId(),
                        command.runId(),
                        CommandType.DRAFT_EXPIRE,
                        RunStatus.CANCELLED,
                        null,
                        null,
                        DRAFT_EXPIRED,
                        admissionTime,
                        Disposition.APPLIED
                ));
    }

    private Mono<CommandResult> retryLocked(
            RetryTechnicalFailure command,
            LockedRun run
    ) {
        if (terminal(run.status())) {
            return Mono.error(conflict("RUN_TERMINAL"));
        }
        if (!working(run.status())) {
            return Mono.error(conflict("TECHNICAL_RETRY_NOT_AVAILABLE"));
        }
        return lockOptionalJob(command.projectId(), command.runId())
                .flatMap(job -> {
                    if (job.isEmpty() || !"RETRY_WAIT".equals(job.get().status())) {
                        return Mono.error(conflict("TECHNICAL_RETRY_NOT_AVAILABLE"));
                    }
                    LockedJob previous = job.get();
                    LockedJob queued = new LockedJob(
                            "QUEUED",
                            previous.checkpointRowNumber()
                    );
                    return databaseNow().flatMap(admissionTime ->
                            queueRetry(
                                            command.projectId(),
                                            command.runId(),
                                            admissionTime
                                    )
                                    .then(touchRun(
                                            command.projectId(),
                                            command.runId(),
                                            run.status(),
                                            admissionTime
                                    ))
                                    .then(appendStateEvent(
                                            command.projectId(),
                                            command.runId(),
                                            run.status(),
                                            run.status(),
                                            command.reasonCode(),
                                            command.actorId(),
                                            admissionTime,
                                            true,
                                            Optional.of(previous)
                                    ))
                                    .then(insertLedger(
                                            command.projectId(),
                                            command.runId(),
                                            CommandType.TECHNICAL_RETRY,
                                            command.idempotencyKeyHash(),
                                            command.actorId(),
                                            command.reasonCode(),
                                            run.status(),
                                            run.status(),
                                             Optional.of(previous),
                                             Optional.of(queued),
                                             command.operationGeneration(),
                                             command.requestFingerprint(),
                                             admissionTime
                                     ))
                                    .thenReturn(result(
                                            command.projectId(),
                                            command.runId(),
                                            CommandType.TECHNICAL_RETRY,
                                            run.status(),
                                            Optional.of(queued),
                                            command.reasonCode(),
                                            admissionTime,
                                            Disposition.APPLIED
                                    )));
                });
    }

    private Mono<CommandResult> deleteLocked(
            DeleteRun command,
            LockedRun run,
            String idempotencyHash
    ) {
        if (!terminal(run.status()) && !cancellable(run.status())) {
            return Mono.error(conflict("RUN_NOT_DELETABLE"));
        }
        return lockOptionalJob(command.projectId(), command.runId())
                .flatMap(previousJob -> {
                    boolean requiresCancellation = !terminal(run.status());
                    if (requiresCancellation) {
                        validateCancellationJob(run, previousJob);
                    }
                    RunStatus resultStatus = requiresCancellation
                            ? RunStatus.CANCELLED
                            : run.status();
                    Optional<LockedJob> resultJob = requiresCancellation
                            ? previousJob.map(job -> new LockedJob(
                                    "CANCELLED",
                                    job.checkpointRowNumber()
                            ))
                            : previousJob;
                    return databaseNow().flatMap(admissionTime -> {
                        Mono<Void> cancellation = requiresCancellation
                                ? updateCancelledRun(
                                        command.projectId(),
                                        command.runId(),
                                        run.status(),
                                        USER_DELETED,
                                        admissionTime
                                )
                                .then(cancelJob(
                                        command.projectId(),
                                        command.runId(),
                                        previousJob,
                                        USER_DELETED,
                                        admissionTime
                                ))
                                .then(revokeApproval(
                                        run.semanticApprovalId(),
                                        USER_DELETED,
                                        admissionTime
                                ))
                                : Mono.empty();
                        return cancellation
                                .then(appendStateEvent(
                                        command.projectId(),
                                        command.runId(),
                                        run.status(),
                                        resultStatus,
                                        USER_DELETED,
                                        command.actorId(),
                                        admissionTime,
                                        run.startedAt() != null,
                                        previousJob
                                ))
                                .then(markRunDeleted(
                                        command.projectId(),
                                        command.runId(),
                                        resultStatus,
                                        command.actorId(),
                                        admissionTime
                                ))
                                .then(insertLedger(
                                        command.projectId(),
                                        command.runId(),
                                        CommandType.DELETE,
                                        idempotencyHash,
                                        command.actorId(),
                                        USER_DELETED,
                                        run.status(),
                                        resultStatus,
                                         previousJob,
                                         resultJob,
                                         0L,
                                         framedFingerprint(
                                                 "push-run-delete-v1",
                                                 command.projectId().toString(),
                                                 command.runId().toString(),
                                                 USER_DELETED
                                         ),
                                         admissionTime
                                 ))
                                .thenReturn(result(
                                        command.projectId(),
                                        command.runId(),
                                        CommandType.DELETE,
                                        resultStatus,
                                        resultJob,
                                        USER_DELETED,
                                        admissionTime,
                                        Disposition.APPLIED
                                ));
                    });
                });
    }

    private Mono<LockedRun> lockRun(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT status, started_at, completed_at, draft_expires_at,
                               source_state, source_artifact_uri, semantic_approval_id,
                               failure_code
                          FROM push_evaluation_runs
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND deleted_at IS NULL
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new LockedRun(
                        RunStatus.valueOf(row.get("status", String.class)),
                        nullableInstant(row.get("started_at")),
                        nullableInstant(row.get("completed_at")),
                        nullableInstant(row.get("draft_expires_at")),
                        row.get("source_state", String.class),
                        row.get("source_artifact_uri", String.class),
                        row.get("semantic_approval_id", UUID.class),
                        row.get("failure_code", String.class)
                ))
                .one();
    }

    private Mono<Void> markRunDeleted(
            UUID projectId,
            UUID runId,
            RunStatus status,
            String actorId,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_runs
                           SET deleted_at = :occurredAt,
                               deleted_by = :actorId,
                               draft_expires_at = CASE
                                   WHEN started_at IS NULL
                                   THEN LEAST(
                                       COALESCE(draft_expires_at, :occurredAt),
                                       :occurredAt
                                   )
                                   ELSE draft_expires_at
                               END,
                               source_expires_at = CASE
                                   WHEN started_at IS NOT NULL
                                    AND completed_at IS NOT NULL
                                   THEN LEAST(
                                       COALESCE(source_expires_at, :occurredAt),
                                       :occurredAt
                                   )
                                   ELSE source_expires_at
                               END,
                               metadata_expires_at = CASE
                                   WHEN completed_at IS NOT NULL
                                   THEN LEAST(
                                       COALESCE(metadata_expires_at, :occurredAt),
                                       :occurredAt
                                   )
                                   ELSE metadata_expires_at
                               END,
                               retention_deadline = LEAST(
                                   COALESCE(retention_deadline, :occurredAt),
                                   :occurredAt
                               ),
                               updated_at = :occurredAt,
                               version = version + 1
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND status = :status
                           AND deleted_at IS NULL
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("actorId", actorId)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("status", status.name())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality deletion lost its run lock"
                        )));
    }

    private Mono<Instant> databaseNow() {
        return database.sql("SELECT clock_timestamp() AS admission_time")
                .map((row, metadata) -> instant(row.get("admission_time")))
                .one();
    }

    private Mono<Optional<LockedJob>> lockOptionalJob(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT status, checkpoint_row_number
                          FROM push_evaluation_jobs
                         WHERE project_id = :projectId
                           AND run_id = :runId
                         FOR UPDATE
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new LockedJob(
                        row.get("status", String.class),
                        number(row.get("checkpoint_row_number"))
                ))
                .one()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private Mono<Long> countPersistedResults(UUID projectId, UUID runId) {
        return database.sql("""
                        SELECT (
                            SELECT count(*)
                              FROM push_evaluation_rows
                             WHERE project_id = :projectId
                               AND run_id = :runId
                        ) + (
                            SELECT count(*)
                              FROM push_row_evaluations
                             WHERE project_id = :projectId
                               AND source_run_id = :runId
                        ) AS result_count
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> longNumber(row.get("result_count")))
                .one();
    }

    private Mono<Void> updateExpiredDraft(
            UUID projectId,
            UUID runId,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_runs
                           SET status = 'CANCELLED',
                               source_state = CASE
                                   WHEN source_state = 'AVAILABLE' THEN 'EXPIRED'
                                   ELSE source_state
                               END,
                               completed_at = :occurredAt,
                               failure_code = 'DRAFT_EXPIRED',
                               updated_at = :occurredAt,
                               version = version + 1
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND status = 'UPLOADED'
                           AND started_at IS NULL
                           AND draft_expires_at <= clock_timestamp()
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", projectId)
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality draft expiry lost its run lock"
                        )));
    }

    private Mono<Void> updateCancelledRun(
            UUID projectId,
            UUID runId,
            RunStatus previousStatus,
            String reasonCode,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_runs
                           SET status = 'CANCELLED',
                               completed_at = :occurredAt,
                               source_state = CASE
                                   WHEN :started
                                       AND retention_deadline IS NOT NULL
                                       AND retention_deadline <= :occurredAt
                                       THEN 'EXPIRED'
                                   ELSE source_state
                               END,
                               source_expires_at = CASE
                                   WHEN :started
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
                                   WHEN :started
                                       THEN :occurredAt + interval '365 days'
                                   ELSE metadata_expires_at
                               END,
                               retention_deadline = CASE
                                   WHEN :started
                                       THEN LEAST(
                                           COALESCE(
                                               retention_deadline,
                                               :occurredAt + interval '7 days'
                                           ),
                                           :occurredAt + interval '7 days'
                                       )
                                   ELSE retention_deadline
                               END,
                               failure_code = COALESCE(failure_code, :reasonCode),
                               updated_at = :occurredAt,
                               version = version + 1
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND status = :previousStatus
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("started", previousStatus != RunStatus.UPLOADED)
                .bind("reasonCode", reasonCode)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("previousStatus", previousStatus.name())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality cancellation lost its run lock"
                        )));
    }

    private Mono<Void> cancelJob(
            UUID projectId,
            UUID runId,
            Optional<LockedJob> job,
            String reasonCode,
            Instant occurredAt
    ) {
        if (job.isEmpty()) {
            return Mono.empty();
        }
        return database.sql("""
                        UPDATE push_evaluation_jobs
                           SET status = 'CANCELLED',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               failure_code = COALESCE(failure_code, :reasonCode),
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND status = :previousStatus
                        """)
                .bind("reasonCode", reasonCode)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("previousStatus", job.get().status())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality cancellation lost its job lock"
                        )));
    }

    private Mono<Void> revokeApproval(
            UUID approvalId,
            String reasonCode,
            Instant occurredAt
    ) {
        if (approvalId == null) {
            return Mono.empty();
        }
        return database.sql("""
                        UPDATE push_semantic_execution_approvals
                           SET status = 'REVOKED',
                               revoked_at = :occurredAt,
                               revocation_reason = :reasonCode
                         WHERE id = :approvalId
                           AND status = 'ACTIVE'
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("reasonCode", reasonCode)
                .bind("approvalId", approvalId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> queueRetry(UUID projectId, UUID runId, Instant occurredAt) {
        return database.sql("""
                        UPDATE push_evaluation_jobs
                           SET status = 'QUEUED',
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL,
                               next_attempt_at = :occurredAt,
                               failure_code = NULL,
                               updated_at = :occurredAt
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND status = 'RETRY_WAIT'
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", projectId)
                .bind("runId", runId)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality technical retry lost its job lock"
                        )));
    }

    private Mono<Void> touchRun(
            UUID projectId,
            UUID runId,
            RunStatus status,
            Instant occurredAt
    ) {
        return database.sql("""
                        UPDATE push_evaluation_runs
                           SET updated_at = :occurredAt,
                               version = version + 1
                         WHERE project_id = :projectId
                           AND id = :runId
                           AND status = :status
                        """)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("status", status.name())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality technical retry lost its run lock"
                        )));
    }

    private Mono<Void> appendStateEvent(
            UUID projectId,
            UUID runId,
            RunStatus previousStatus,
            RunStatus resultStatus,
            String reasonCode,
            String actorId,
            Instant occurredAt,
            boolean evaluationStarted,
            Optional<LockedJob> job
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :runId,
                            (SELECT COALESCE(max(sequence_number), 0) + 1
                               FROM push_evaluation_state_events
                              WHERE run_id = :runId),
                            :previousStatus, :resultStatus, :reasonCode,
                            :actorId, :occurredAt,
                            jsonb_strip_nulls(jsonb_build_object(
                                'evaluationStarted', :evaluationStarted,
                                'jobPreviousStatus', :jobPreviousStatus,
                                'checkpointRowNumber', :checkpointRowNumber
                            ))
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("previousStatus", previousStatus.name())
                .bind("resultStatus", resultStatus.name())
                .bind("reasonCode", reasonCode)
                .bind("actorId", actorId)
                .bind("occurredAt", timestamp(occurredAt))
                .bind("evaluationStarted", evaluationStarted);
        spec = job.isPresent()
                ? spec.bind("jobPreviousStatus", job.get().status())
                        .bind("checkpointRowNumber", job.get().checkpointRowNumber())
                : spec.bindNull("jobPreviousStatus", String.class)
                        .bindNull("checkpointRowNumber", Integer.class);
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality command state event was not appended"
                        )));
    }

    private Mono<Void> insertLedger(
            UUID projectId,
            UUID runId,
            CommandType commandType,
            String idempotencyKeyHash,
            String actorId,
            String reasonCode,
            RunStatus previousRunStatus,
            RunStatus resultRunStatus,
            Optional<LockedJob> previousJob,
            Optional<LockedJob> resultJob,
            long operationGeneration,
            String requestFingerprint,
            Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_evaluation_run_commands (
                            id, project_id, run_id, command_type,
                            idempotency_key_hash, actor_id, reason_code,
                            previous_run_status, result_run_status,
                            previous_job_status, result_job_status,
                            checkpoint_row_number, operation_generation,
                            request_fingerprint, occurred_at
                        ) VALUES (
                            :id, :projectId, :runId, :commandType,
                            :idempotencyKeyHash, :actorId, :reasonCode,
                            :previousRunStatus, :resultRunStatus,
                            :previousJobStatus, :resultJobStatus,
                            :checkpointRowNumber, :operationGeneration,
                            :requestFingerprint, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("commandType", commandType.name())
                .bind("idempotencyKeyHash", idempotencyKeyHash)
                .bind("actorId", actorId)
                .bind("reasonCode", reasonCode)
                .bind("previousRunStatus", previousRunStatus.name())
                .bind("resultRunStatus", resultRunStatus.name())
                .bind("operationGeneration", operationGeneration)
                .bind("requestFingerprint", requestFingerprint)
                .bind("occurredAt", timestamp(occurredAt));
        if (previousJob.isPresent() && resultJob.isPresent()) {
            spec = spec.bind("previousJobStatus", previousJob.get().status())
                    .bind("resultJobStatus", resultJob.get().status())
                    .bind("checkpointRowNumber", resultJob.get().checkpointRowNumber());
        } else {
            spec = spec.bindNull("previousJobStatus", String.class)
                    .bindNull("resultJobStatus", String.class)
                    .bindNull("checkpointRowNumber", Integer.class);
        }
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Push Quality command ledger was not appended"
                        )));
    }

    private Mono<CommandResult> findLedger(
            UUID projectId,
            UUID runId,
            CommandType commandType,
            String idempotencyKeyHash
    ) {
        return database.sql("""
                        SELECT result_run_status, result_job_status,
                               checkpoint_row_number, reason_code, occurred_at
                          FROM push_evaluation_run_commands
                         WHERE project_id = :projectId
                           AND run_id = :runId
                           AND command_type = :commandType
                           AND idempotency_key_hash = :idempotencyKeyHash
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("commandType", commandType.name())
                .bind("idempotencyKeyHash", idempotencyKeyHash)
                .map((row, metadata) -> new CommandResult(
                        projectId,
                        runId,
                        commandType,
                        RunStatus.valueOf(row.get("result_run_status", String.class)),
                        row.get("result_job_status", String.class),
                        nullableNumber(row.get("checkpoint_row_number")),
                        row.get("reason_code", String.class),
                        instant(row.get("occurred_at")),
                        Disposition.APPLIED
                ))
                .one();
    }

    private static CommandResult replayed(CommandResult result) {
        return new CommandResult(
                result.projectId(),
                result.runId(),
                result.commandType(),
                result.runStatus(),
                result.jobStatus(),
                result.checkpointRowNumber(),
                result.reasonCode(),
                result.occurredAt(),
                Disposition.REPLAYED
        );
    }

    private static CommandResult replayedCancellation(
            CancelRun command,
            LockedRun run,
            Optional<LockedJob> job
    ) {
        return result(
                command.projectId(),
                command.runId(),
                CommandType.CANCEL,
                RunStatus.CANCELLED,
                job,
                command.reasonCode(),
                run.completedAt() == null ? command.occurredAt() : run.completedAt(),
                Disposition.REPLAYED
        );
    }

    private static CommandResult result(
            UUID projectId,
            UUID runId,
            CommandType commandType,
            RunStatus runStatus,
            Optional<LockedJob> job,
            String reasonCode,
            Instant occurredAt,
            Disposition disposition
    ) {
        return new CommandResult(
                projectId,
                runId,
                commandType,
                runStatus,
                job.map(LockedJob::status).orElse(null),
                job.map(LockedJob::checkpointRowNumber).orElse(null),
                reasonCode,
                occurredAt,
                disposition
        );
    }

    private static void validateCancellationJob(
            LockedRun run,
            Optional<LockedJob> job
    ) {
        if (run.status() == RunStatus.UPLOADED) {
            if (job.isPresent()) {
                throw new IllegalStateException(
                        "Never-started Push Quality draft unexpectedly has a worker job"
                );
            }
            return;
        }
        if (job.isEmpty()
                || !("QUEUED".equals(job.get().status())
                || "CLAIMED".equals(job.get().status())
                || "RETRY_WAIT".equals(job.get().status()))) {
            throw new IllegalStateException(
                    "Working Push Quality run does not have cancellable durable work"
            );
        }
    }

    private static void requireNotTerminal(RunStatus status) {
        if (terminal(status)) {
            throw conflict("RUN_TERMINAL");
        }
    }

    private static boolean cancellable(RunStatus status) {
        return status == RunStatus.UPLOADED || working(status);
    }

    private static boolean working(RunStatus status) {
        return status == RunStatus.VALIDATING
                || status == RunStatus.EVALUATING
                || status == RunStatus.AGGREGATING;
    }

    private static boolean terminal(RunStatus status) {
        return status == RunStatus.COMPLETED
                || status == RunStatus.FAILED
                || status == RunStatus.CANCELLED;
    }

    private static ResponseStatusException conflict(String reasonCode) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reasonCode);
    }

    private static String deterministicHash(
            CommandType commandType,
            UUID projectId,
            UUID runId
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String framed = "push-quality-command-v1\n"
                    + commandType.name() + "\n"
                    + projectId + "\n"
                    + runId;
            return HexFormat.of().formatHex(
                    digest.digest(framed.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required Push Quality job counter is missing");
    }

    private static Integer nullableNumber(Object value) {
        return value == null ? null : number(value);
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Required Push Quality count is missing");
    }

    private static Instant instant(Object value) {
        Instant result = nullableInstant(value);
        if (result == null) {
            throw new IllegalStateException("Required Push Quality timestamp is missing");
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
        throw new IllegalStateException(
                "Unsupported Push Quality timestamp type: " + value.getClass()
        );
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record LockedRun(
            RunStatus status,
            Instant startedAt,
            Instant completedAt,
            Instant retentionDeadline,
            String sourceState,
            String sourceArtifactUri,
            UUID semanticApprovalId,
            String failureCode
    ) {
    }

    private record LockedJob(String status, int checkpointRowNumber) {
    }
}
