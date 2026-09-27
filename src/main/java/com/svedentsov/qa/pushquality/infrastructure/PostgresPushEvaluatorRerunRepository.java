package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.agent.PushMessageSemanticEvaluatorAgent;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionMaterial;
import com.svedentsov.qa.pushquality.application.PushEvaluatorRerunPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorExecutionStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Operation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Result;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Retry;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/** Transactional PostgreSQL operation ledger and lease-fenced target queue. */
@Repository
public class PostgresPushEvaluatorRerunRepository
    implements PushEvaluatorRerunPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorRerunRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<Operation> create(Create command) {
        Create exact = Objects.requireNonNull(command, "command");
        return Mono.defer(() -> lockIdempotencyKey(exact)
            .then(findByIdempotencyKey(exact.projectId(), exact.sourceRunId(),
                exact.idempotencyKeyHash(), exact.generation()))
            .flatMap(existing -> replay(existing, exact))
            .switchIfEmpty(Mono.defer(() -> loadSources(exact)
                .collectList()
                .flatMap(sources -> createNew(exact, sources)))))
            .as(transactions::transactional)
            .onErrorResume(DuplicateKeyException.class, error ->
                findReplay(exact.projectId(), exact.sourceRunId(),
                    exact.idempotencyKeyHash(), exact.requestFingerprint(),
                    exact.generation())
                    .switchIfEmpty(Mono.error(error)));
    }

    @Override
    public Mono<Operation> findReplay(
        UUID projectId,
        UUID sourceRunId,
        String idempotencyKeyHash,
        String requestFingerprint,
        long generation
    ) {
        return findByIdempotencyKey(
                projectId, sourceRunId, idempotencyKeyHash, generation
            )
            .flatMap(existing -> {
                if (!existing.requestFingerprint().equals(requestFingerprint)) {
                    return Mono.error(conflict(
                        "EVALUATOR_RERUN_IDEMPOTENCY_PAYLOAD_MISMATCH"
                    ));
                }
                return Mono.just(existing.operation());
            });
    }

    @Override
    public Mono<Operation> find(
        UUID projectId,
        UUID sourceRunId,
        UUID operationId
    ) {
        return database.sql(operationSelect() + """
                 WHERE operation.project_id = :projectId
                   AND operation.source_run_id = :sourceRunId
                   AND operation.id = :operationId
                """)
            .bind("projectId", projectId)
            .bind("sourceRunId", sourceRunId)
            .bind("operationId", operationId)
            .map((row, metadata) -> mapOperation(row))
            .one();
    }

    @Override
    public Mono<ClaimedTarget> claimNext(
        String leaseOwner,
        Instant claimedAt,
        Duration leaseDuration
    ) {
        String owner = required(leaseOwner, "leaseOwner", 160);
        Instant at = Objects.requireNonNull(claimedAt, "claimedAt");
        Duration duration = positive(leaseDuration, "leaseDuration");
        UUID leaseToken = UUID.randomUUID();
        return database.sql("""
                WITH candidate AS (
                    SELECT target.id
                      FROM push_evaluator_rerun_targets target
                      JOIN push_evaluator_rerun_operations operation
                        ON operation.id = target.operation_id
                       AND operation.project_id = target.project_id
                       AND operation.source_run_id = target.source_run_id
                     WHERE operation.status IN ('QUEUED', 'RUNNING')
                       AND EXISTS (
                           SELECT 1 FROM push_semantic_execution_approvals approval
                            WHERE approval.id = operation.approval_id
                              AND approval.project_id = operation.project_id
                              AND approval.run_id = operation.source_run_id
                              AND approval.evaluation_subject_type = 'EVALUATOR_RERUN'
                              AND approval.evaluation_subject_id = operation.id
                              AND approval.status = 'ACTIVE'
                              AND approval.expires_at > :claimedAt
                       )
                       AND target.retention_deadline > :claimedAt
                       AND (
                           (target.status IN ('READY', 'RETRY_WAIT')
                               AND target.next_attempt_at <= :claimedAt)
                           OR (target.status = 'RUNNING'
                               AND target.lease_expires_at <= :claimedAt)
                       )
                     ORDER BY target.next_attempt_at, target.created_at, target.id
                     LIMIT 1
                     FOR UPDATE OF target SKIP LOCKED
                ), claimed AS (
                    UPDATE push_evaluator_rerun_targets target
                       SET status = 'RUNNING',
                           attempt_number = target.attempt_number + 1,
                           lease_owner = :leaseOwner,
                           lease_token = :leaseToken,
                           lease_expires_at = :leaseExpiresAt,
                           version = target.version + 1,
                           failure_code = NULL
                      FROM candidate
                     WHERE target.id = candidate.id
                     RETURNING target.*
                ), activated AS (
                    UPDATE push_evaluator_rerun_operations operation
                       SET status = 'RUNNING'
                      FROM claimed target
                     WHERE operation.id = target.operation_id
                       AND operation.project_id = target.project_id
                       AND operation.source_run_id = target.source_run_id
                       AND operation.status = 'QUEUED'
                     RETURNING operation.id
                )
                SELECT target.*, operation.evaluator_code,
                       operation.pinned_evaluator_version_id,
                       operation.pinned_evaluator_version,
                       operation.definition_digest,
                       operation.config_fingerprint,
                       operation.approval_id
                  FROM claimed target
                  JOIN push_evaluator_rerun_operations operation
                    ON operation.id = target.operation_id
                   AND operation.project_id = target.project_id
                   AND operation.source_run_id = target.source_run_id
                """)
            .bind("claimedAt", at)
            .bind("leaseOwner", owner)
            .bind("leaseToken", leaseToken)
            .bind("leaseExpiresAt", at.plus(duration))
            .map((row, metadata) -> mapClaimedTarget(row))
            .one();
    }

    @Override
    public Mono<Integer> expireDueTargets(Instant expiredAt, int limit) {
        Instant at = Objects.requireNonNull(expiredAt, "expiredAt");
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException("expiry sweep limit is invalid");
        }
        return database.sql("""
                WITH candidates AS (
                    SELECT target.id
                      FROM push_evaluator_rerun_targets target
                      JOIN push_evaluator_rerun_operations operation
                        ON operation.id = target.operation_id
                       AND operation.project_id = target.project_id
                       AND operation.source_run_id = target.source_run_id
                      JOIN push_semantic_execution_approvals approval
                        ON approval.id = operation.approval_id
                       AND approval.project_id = operation.project_id
                       AND approval.run_id = operation.source_run_id
                     WHERE operation.status IN ('QUEUED', 'RUNNING')
                       AND (target.retention_deadline <= :expiredAt
                            OR approval.status <> 'ACTIVE'
                            OR approval.expires_at <= :expiredAt)
                       AND (target.status IN ('READY', 'RETRY_WAIT')
                            OR (target.status = 'RUNNING'
                                AND target.lease_expires_at <= :expiredAt))
                     ORDER BY target.retention_deadline, target.created_at, target.id
                     LIMIT :limit
                     FOR UPDATE OF target SKIP LOCKED
                ), expired AS (
                    UPDATE push_evaluator_rerun_targets target
                       SET status = 'FAILED',
                           lease_owner = NULL,
                           lease_token = NULL,
                           lease_expires_at = NULL,
                           failure_code = CASE
                               WHEN target.retention_deadline <= :expiredAt
                                   THEN 'EVALUATOR_RERUN_SOURCE_CONTENT_EXPIRED'
                               ELSE 'EVALUATOR_RERUN_APPROVAL_EXPIRED'
                           END,
                           completed_at = :expiredAt,
                           version = target.version + 1
                      FROM candidates
                     WHERE target.id = candidates.id
                     RETURNING target.id, target.operation_id, target.project_id,
                               target.source_run_id, target.failure_code,
                               target.completed_at
                )
                SELECT id, operation_id, project_id, source_run_id,
                       failure_code, completed_at
                  FROM expired
                 ORDER BY id
                """)
            .bind("expiredAt", at)
            .bind("limit", limit)
            .map((row, metadata) -> new ExpiredTarget(
                required(row, "id", UUID.class),
                required(row, "operation_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "source_run_id", UUID.class),
                required(row, "failure_code", String.class),
                instant(row.get("completed_at"))
            ))
            .all()
            .collectList()
            .flatMapMany(expiredTargets -> Flux.fromIterable(expiredTargets)
                .concatMap(expired -> terminalizeExpiredAnchor(expired)
                .then(updateOperationCounters(
                    expired.operationId(), expired.projectId(),
                    expired.sourceRunId(), "FAILED", expired.completedAt()
                ))
                .thenReturn(1), 1))
            .reduce(0, Integer::sum)
            .as(transactions::transactional);
    }

    @Override
    public Mono<PinnedEvaluator> findPinnedEvaluator(
        UUID projectId,
        UUID sourceRunId,
        UUID operationId
    ) {
        return database.sql("""
                SELECT operation.project_id, operation.evaluator_code,
                       operation.pinned_evaluator_version_id,
                       operation.pinned_evaluator_version,
                       operation.definition_digest,
                       operation.config_fingerprint,
                       operation.pinned_material_json,
                       operation.task_versions_json
                  FROM push_evaluator_rerun_operations operation
                 WHERE operation.project_id = :projectId
                   AND operation.source_run_id = :sourceRunId
                   AND operation.id = :operationId
                """)
            .bind("projectId", projectId)
            .bind("sourceRunId", sourceRunId)
            .bind("operationId", operationId)
            .map((row, metadata) -> new PinnedEvaluator(
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "pinned_evaluator_version_id", UUID.class),
                required(row, "pinned_evaluator_version", Integer.class),
                required(row, "definition_digest", String.class),
                required(row, "config_fingerprint", String.class),
                readJson(row.get("pinned_material_json"),
                    PushEvaluatorExecutionMaterial.class),
                readJson(row.get("task_versions_json"),
                    PushSemanticBatchVersions.class)
            ))
            .one();
    }

    @Override
    public Mono<Boolean> renewLease(
        ClaimedTarget target,
        Instant renewedAt,
        Duration leaseDuration
    ) {
        Objects.requireNonNull(target, "target");
        Instant at = Objects.requireNonNull(renewedAt, "renewedAt");
        return database.sql("""
                UPDATE push_evaluator_rerun_targets
                   SET lease_expires_at = :expiresAt,
                       version = version + 1
                 WHERE id = :targetId
                   AND operation_id = :operationId
                   AND project_id = :projectId
                   AND source_run_id = :sourceRunId
                   AND status = 'RUNNING'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > :renewedAt
                   AND retention_deadline > :renewedAt
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_rerun_operations operation
                         JOIN push_semantic_execution_approvals approval
                           ON approval.id = operation.approval_id
                          AND approval.project_id = operation.project_id
                          AND approval.run_id = operation.source_run_id
                        WHERE operation.id = push_evaluator_rerun_targets.operation_id
                          AND operation.project_id = push_evaluator_rerun_targets.project_id
                          AND operation.source_run_id = push_evaluator_rerun_targets.source_run_id
                          AND operation.status = 'RUNNING'
                          AND approval.evaluation_subject_type = 'EVALUATOR_RERUN'
                          AND approval.evaluation_subject_id = operation.id
                          AND approval.status = 'ACTIVE'
                          AND approval.expires_at > :renewedAt
                   )
                """)
            .bind("expiresAt", at.plus(positive(leaseDuration, "leaseDuration")))
            .bind("targetId", target.targetId())
            .bind("operationId", target.operationId())
            .bind("projectId", target.projectId())
            .bind("sourceRunId", target.sourceRunId())
            .bind("leaseOwner", target.leaseOwner())
            .bind("leaseToken", target.leaseToken())
            .bind("renewedAt", at)
            .fetch().rowsUpdated().map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> complete(ClaimedTarget target, Result result) {
        Objects.requireNonNull(target, "target");
        Result exactResult = Objects.requireNonNull(result, "result");
        EvaluatorResultEnvelope envelope = exactResult.envelope();
        boolean completedExecution = switch (envelope.status()) {
            case COMPLETED, ABSTAINED ->
                envelope.executionStatus() == EvaluatorExecutionStatus.COMPLETED;
            case SKIPPED ->
                envelope.executionStatus() == EvaluatorExecutionStatus.NOT_CALLED;
            case UNAVAILABLE, FAILED -> false;
        };
        if (!target.evaluatorCode().equals(envelope.evaluatorCode())
            || !target.evaluatorVersionId().equals(envelope.evaluatorVersionId())
            || target.evaluatorVersion() != envelope.evaluatorVersion()
            || !target.definitionDigest().equals(envelope.definitionDigest())
            || !"ADVISORY".equals(envelope.decisionAuthority())
            || !completedExecution) {
            return Mono.error(new IllegalArgumentException(
                "rerun result does not match the pinned successful evaluator"
            ));
        }
        return updateTerminalTarget(target, "COMPLETED", null,
                exactResult.completedAt(), json(exactResult.envelope()))
            .flatMap(updated -> updated
                ? terminalizeAnchor(target, "COMPLETED", null,
                    exactResult.completedAt())
                .then(updateOperationCounters(target.operationId(),
                    target.projectId(), target.sourceRunId(), "COMPLETED",
                    exactResult.completedAt()))
                    .thenReturn(true)
                : Mono.just(false))
            .as(transactions::transactional);
    }

    @Override
    public Mono<Boolean> scheduleRetry(ClaimedTarget target, Retry retry) {
        Objects.requireNonNull(target, "target");
        Retry exactRetry = Objects.requireNonNull(retry, "retry");
        return database.sql("""
                UPDATE push_evaluator_rerun_targets
                   SET status = 'RETRY_WAIT',
                       next_attempt_at = :nextAttemptAt,
                       lease_owner = NULL, lease_token = NULL,
                       lease_expires_at = NULL,
                       failure_code = :failureCode,
                       version = version + 1
                 WHERE id = :targetId AND operation_id = :operationId
                   AND project_id = :projectId AND source_run_id = :sourceRunId
                   AND status = 'RUNNING' AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > :occurredAt
                   AND retention_deadline > :occurredAt
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_rerun_operations operation
                         JOIN push_semantic_execution_approvals approval
                           ON approval.id = operation.approval_id
                          AND approval.project_id = operation.project_id
                          AND approval.run_id = operation.source_run_id
                        WHERE operation.id = push_evaluator_rerun_targets.operation_id
                          AND operation.project_id = push_evaluator_rerun_targets.project_id
                          AND operation.source_run_id = push_evaluator_rerun_targets.source_run_id
                          AND operation.status = 'RUNNING'
                          AND approval.evaluation_subject_type = 'EVALUATOR_RERUN'
                          AND approval.evaluation_subject_id = operation.id
                          AND approval.status = 'ACTIVE'
                          AND approval.expires_at > :occurredAt
                   )
                """)
            .bind("nextAttemptAt", exactRetry.occurredAt().plus(exactRetry.delay()))
            .bind("failureCode", exactRetry.failureCode())
            .bind("targetId", target.targetId())
            .bind("operationId", target.operationId())
            .bind("projectId", target.projectId())
            .bind("sourceRunId", target.sourceRunId())
            .bind("leaseOwner", target.leaseOwner())
            .bind("leaseToken", target.leaseToken())
            .bind("occurredAt", exactRetry.occurredAt())
            .fetch().rowsUpdated().map(updated -> updated == 1)
            .as(transactions::transactional);
    }

    @Override
    public Mono<Boolean> fail(
        ClaimedTarget target,
        String failureCode,
        Instant failedAt
    ) {
        Objects.requireNonNull(target, "target");
        String code = safeFailureCode(failureCode);
        Instant at = Objects.requireNonNull(failedAt, "failedAt");
        return updateTerminalTarget(target, "FAILED", code, at, null)
            .flatMap(updated -> updated
                ? terminalizeAnchor(target, "FAILED", code, at)
                    .then(updateOperationCounters(target.operationId(),
                        target.projectId(), target.sourceRunId(), "FAILED", at))
                    .thenReturn(true)
                : Mono.just(false))
            .as(transactions::transactional);
    }

    @Override
    public Mono<QueueSnapshot> queueSnapshot() {
        Instant observedAt = Instant.now();
        return database.sql("""
                SELECT count(*) AS depth,
                       COALESCE(
                           extract(epoch FROM (:observedAt - min(target.created_at))),
                           0
                       ) AS oldest_age_seconds
                  FROM push_evaluator_rerun_targets target
                  JOIN push_evaluator_rerun_operations operation
                    ON operation.id = target.operation_id
                   AND operation.project_id = target.project_id
                   AND operation.source_run_id = target.source_run_id
                 WHERE operation.status IN ('QUEUED', 'RUNNING')
                   AND ((target.status IN ('READY', 'RETRY_WAIT')
                         AND target.next_attempt_at <= :observedAt)
                     OR (target.status = 'RUNNING'
                         AND target.lease_expires_at <= :observedAt))
                """)
            .bind("observedAt", observedAt)
            .map((row, metadata) -> new QueueSnapshot(
                longValue(row.get("depth")),
                Duration.ofMillis(Math.max(0L, Math.round(
                    doubleValue(row.get("oldest_age_seconds")) * 1000d
                ))),
                observedAt
            ))
            .one();
    }

    private Mono<Operation> createNew(Create command, List<SourceTarget> sources) {
        if (sources.isEmpty()) {
            return Mono.error(conflict("EVALUATOR_RERUN_TARGET_NOT_FOUND"));
        }
        int expectedAuditRows = sources.getFirst().auditRowCount();
        if (expectedAuditRows < 1 || sources.size() != expectedAuditRows) {
            return Mono.error(conflict(
                "EVALUATOR_RERUN_AUDIT_SOURCE_INCOMPLETE"
            ));
        }
        Instant sourceRetention = sources.stream()
            .map(SourceTarget::retentionDeadline)
            .min(Instant::compareTo)
            .orElseThrow();
        if (!command.approvalExpiresAt().isAfter(command.occurredAt())
            || !sourceRetention.isAfter(command.occurredAt())) {
            return Mono.error(conflict("EVALUATOR_RERUN_SOURCE_CONTENT_EXPIRED"));
        }
        return insertOperation(command, sources.size())
            .then(insertApproval(command,
                command.approvalExpiresAt().isBefore(sourceRetention)
                    ? command.approvalExpiresAt() : sourceRetention))
            .thenMany(Flux.fromIterable(sources)
                .concatMap(source -> insertTargetAndAnchor(command, source)))
            .then(find(command.projectId(), command.sourceRunId(), command.operationId()))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "created evaluator rerun operation could not be read"
            )));
    }

    private Flux<SourceTarget> loadSources(Create command) {
        return database.sql("""
                SELECT source_row.id AS source_row_id,
                       source_row.origin_row_id,
                       source_row.row_number,
                       source_row.latest_row_evaluation_id,
                       (SELECT count(*)::INTEGER
                          FROM push_evaluation_rows audit_row
                         WHERE audit_row.project_id = run.project_id
                           AND audit_row.run_id = run.id) AS audit_row_count,
                       source_row.display_metrics_json::text AS display_metrics_json,
                       source_row.requires_human_review,
                       evaluation.content_revision_id,
                       evaluation.revision_number,
                       revision.artifact_locator AS encrypted_artifact_locator,
                       revision.content_hash,
                       LEAST(run.retention_deadline, revision.retention_deadline)
                           AS retention_deadline
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_rows source_row
                    ON source_row.project_id = run.project_id
                   AND source_row.run_id = run.id
                  JOIN push_row_evaluations evaluation
                    ON evaluation.id = source_row.latest_row_evaluation_id
                   AND evaluation.project_id = source_row.project_id
                   AND evaluation.source_run_id = source_row.run_id
                   AND evaluation.source_row_id = source_row.id
                  JOIN push_content_revisions revision
                    ON revision.id = evaluation.content_revision_id
                   AND revision.project_id = source_row.project_id
                   AND revision.origin_row_id = source_row.origin_row_id
                 WHERE run.project_id = :projectId
                   AND run.id = :sourceRunId
                   AND run.status = 'COMPLETED'
                   AND run.source_state = 'AVAILABLE'
                   AND run.retention_deadline > :occurredAt
                   AND source_row.source_state = 'AVAILABLE'
                   AND source_row.content_visibility = 'AVAILABLE'
                   AND evaluation.status = 'COMPLETED'
                   AND evaluation.execution_kind <> 'EVALUATOR_RERUN'
                   AND revision.content_visibility = 'AVAILABLE'
                   AND revision.retention_deadline > :occurredAt
                 ORDER BY source_row.row_number, source_row.id
                 FOR SHARE OF run, source_row, evaluation, revision
                """)
            .bind("projectId", command.projectId())
            .bind("sourceRunId", command.sourceRunId())
            .bind("occurredAt", command.occurredAt())
            .map((row, metadata) -> new SourceTarget(
                required(row, "source_row_id", UUID.class),
                required(row, "origin_row_id", UUID.class),
                required(row, "row_number", Integer.class),
                required(row, "latest_row_evaluation_id", UUID.class),
                required(row, "audit_row_count", Integer.class),
                required(row, "content_revision_id", UUID.class),
                required(row, "revision_number", Integer.class),
                required(row, "encrypted_artifact_locator", String.class),
                required(row, "content_hash", String.class),
                instant(row.get("retention_deadline")),
                required(row, "display_metrics_json", String.class),
                required(row, "requires_human_review", Boolean.class)
            )).all();
    }

    private Mono<Void> lockIdempotencyKey(Create command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    :lockKey, 924
                )) AS locked
                """)
            .bind("lockKey", command.projectId() + ":" + command.sourceRunId()
                + ":" + command.idempotencyKeyHash() + ":" + command.generation())
            .fetch().one().then();
    }

    private Mono<ReplayRow> findByIdempotencyKey(
        UUID projectId,
        UUID sourceRunId,
        String idempotencyKeyHash,
        long generation
    ) {
        return database.sql(operationSelect() + """
                 WHERE operation.project_id = :projectId
                   AND operation.source_run_id = :sourceRunId
                   AND operation.idempotency_key_hash = :idempotencyKeyHash
                   AND operation.generation = :generation
                """)
            .bind("projectId", projectId)
            .bind("sourceRunId", sourceRunId)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("generation", generation)
            .map((row, metadata) -> new ReplayRow(
                mapOperation(row),
                required(row, "request_fingerprint", String.class)
            ))
            .one();
    }

    private Mono<Operation> replay(ReplayRow existing, Create command) {
        if (!existing.requestFingerprint().equals(command.requestFingerprint())) {
            return Mono.error(conflict(
                "EVALUATOR_RERUN_IDEMPOTENCY_PAYLOAD_MISMATCH"
            ));
        }
        return Mono.just(existing.operation());
    }

    private Mono<Void> insertOperation(Create command, int targetCount) {
        PinnedEvaluator pinned = command.pinnedEvaluator();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_evaluator_rerun_operations (
                    id, project_id, source_run_id, evaluator_code, target_kind,
                    pinned_evaluator_version_id, pinned_evaluator_version,
                    definition_digest, config_fingerprint, pinned_material_json,
                    task_versions_json, approval_id, idempotency_key_hash,
                    request_fingerprint, generation, created_by, status,
                    target_count, completed_count, failed_count, created_at
                ) VALUES (
                    :id, :projectId, :sourceRunId, :evaluatorCode, 'AUDIT',
                    :versionId, :version, :definitionDigest,
                    :configFingerprint, CAST(:material AS jsonb),
                    CAST(:taskVersions AS jsonb), :approvalId, :keyHash,
                    :requestFingerprint, :generation, :createdBy, 'QUEUED',
                    :targetCount, 0, 0, :createdAt
                )
                """)
            .bind("id", command.operationId())
            .bind("projectId", command.projectId())
            .bind("sourceRunId", command.sourceRunId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("versionId", pinned.evaluatorVersionId())
            .bind("version", pinned.evaluatorVersion())
            .bind("definitionDigest", pinned.definitionDigest())
            .bind("configFingerprint", pinned.configFingerprint())
            .bind("material", json(pinned.material()))
            .bind("taskVersions", json(pinned.taskVersions()))
            .bind("approvalId", command.approvalId())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("generation", command.generation())
            .bind("createdBy", command.actorId())
            .bind("targetCount", targetCount)
            .bind("createdAt", command.occurredAt());
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<Void> insertApproval(Create command, Instant approvalExpiresAt) {
        return database.sql("""
                INSERT INTO push_semantic_execution_approvals (
                    id, project_id, run_id, evaluation_subject_type,
                    evaluation_subject_id, agent_name, config_fingerprint,
                    permission_code, authorized_read_scopes,
                    authorized_write_scopes, status, created_by, created_at,
                    expires_at, revoked_at, revocation_reason
                ) VALUES (
                    :id, :projectId, :runId, 'EVALUATOR_RERUN', :subjectId,
                    :agentName, :configFingerprint, :permission,
                    CAST(:readScopes AS jsonb), CAST(:writeScopes AS jsonb),
                    'ACTIVE', :createdBy, :createdAt, :expiresAt, NULL, NULL
                )
                """)
            .bind("id", command.approvalId())
            .bind("projectId", command.projectId())
            .bind("runId", command.sourceRunId())
            .bind("subjectId", command.operationId())
            .bind("agentName", PushMessageSemanticEvaluatorAgent.AGENT_NAME)
            .bind("configFingerprint", command.pinnedEvaluator().configFingerprint())
            .bind("permission", PushMessageSemanticEvaluatorAgent.EXECUTE_PERMISSION)
            .bind("readScopes", "[\""
                + PushMessageSemanticEvaluatorAgent.BATCH_READ_SCOPE + "\"]")
            .bind("writeScopes", "[\""
                + PushMessageSemanticEvaluatorAgent.STAGE_WRITE_SCOPE + "\"]")
            .bind("createdBy", command.actorId())
            .bind("createdAt", command.occurredAt())
            .bind("expiresAt", approvalExpiresAt)
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertTargetAndAnchor(Create command, SourceTarget source) {
        UUID targetId = UUID.randomUUID();
        Instant createdAt = command.occurredAt();
        String rowKeyHash = sha256(command.operationId() + ":" + targetId);
        String rowFingerprint = com.svedentsov.qa.pushquality.domain
            .PushOperationContracts.framedFingerprint(
                "evaluator-rerun-target-v1", command.requestFingerprint(),
                source.sourceRowId().toString(), source.sourceRowEvaluationId().toString()
            );
        return database.sql("""
                INSERT INTO push_evaluator_rerun_targets (
                    id, operation_id, project_id, source_run_id, source_row_id,
                    origin_row_id, source_row_evaluation_id, row_number,
                    content_revision_id, content_artifact_locator, content_hash,
                    retention_deadline, status, attempt_number, next_attempt_at,
                    lease_owner, lease_token, lease_expires_at, version,
                    result_envelope_json, failure_code, created_at, completed_at
                ) VALUES (
                    :id, :operationId, :projectId, :sourceRunId, :sourceRowId,
                    :originRowId, :sourceRowEvaluationId, :rowNumber,
                    :contentRevisionId, :artifactLocator, :contentHash,
                    :retentionDeadline, 'READY', 0, :createdAt,
                    NULL, NULL, NULL, 0, NULL, NULL, :createdAt, NULL
                )
                """)
            .bind("id", targetId)
            .bind("operationId", command.operationId())
            .bind("projectId", command.projectId())
            .bind("sourceRunId", command.sourceRunId())
            .bind("sourceRowId", source.sourceRowId())
            .bind("originRowId", source.originRowId())
            .bind("sourceRowEvaluationId", source.sourceRowEvaluationId())
            .bind("rowNumber", source.rowNumber())
            .bind("contentRevisionId", source.contentRevisionId())
            .bind("artifactLocator", source.artifactLocator())
            .bind("contentHash", source.contentHash())
            .bind("retentionDeadline", source.retentionDeadline())
            .bind("createdAt", createdAt)
            .fetch().rowsUpdated()
            .flatMap(inserted -> inserted == 1
                ? insertAnchor(command, source, targetId, rowKeyHash,
                    rowFingerprint, createdAt)
                : Mono.error(new IllegalStateException(
                    "evaluator rerun target insert did not affect one row"
                )))
            .then();
    }

    private Mono<Void> insertAnchor(
        Create command,
        SourceTarget source,
        UUID targetId,
        String rowKeyHash,
        String rowFingerprint,
        Instant createdAt
    ) {
        PushSemanticBatchVersions versions = command.pinnedEvaluator().taskVersions();
        return database.sql("""
                INSERT INTO push_row_evaluations (
                    id, project_id, source_run_id, root_run_id, source_row_id,
                    origin_row_id, parent_row_evaluation_id, content_revision_id,
                    revision_number, trigger, execution_kind, status,
                    contributes_to_batch_verdict, system_verdict, quality_score,
                    max_severity, semantic_state, profile_version, rule_version,
                    prompt_version, rubric_version, model_capability_profile_version,
                    model_fingerprint, evaluation_fingerprint,
                    semantic_cache_policy, cache_status, latest_semantic_execution_id,
                    approval_id, attempt_count, version, idempotency_key_hash,
                    request_fingerprint, command_reason, display_metrics_json,
                    requires_human_review, failure_code, created_by, created_at,
                    started_at, completed_at
                ) VALUES (
                    :id, :projectId, :sourceRunId, :sourceRunId, :sourceRowId,
                    :originRowId, NULL, :contentRevisionId, :revisionNumber,
                    'EVALUATOR_RERUN', 'EVALUATOR_RERUN', 'EVALUATING', FALSE,
                    NULL, NULL, NULL, 'QUEUED', NULL,
                    'evaluator-rerun-v1', :promptVersion, :rubricVersion,
                    :modelCapabilityVersion, :modelFingerprint,
                    :configFingerprint, 'BYPASS', 'BYPASSED', NULL, :approvalId,
                    0, 0, :idempotencyKeyHash, :requestFingerprint,
                    'EVALUATOR_RERUN', CAST(:displayMetrics AS jsonb),
                    :requiresHumanReview, NULL, :createdBy, :createdAt,
                    :createdAt, NULL
                )
                """)
            .bind("id", targetId)
            .bind("projectId", command.projectId())
            .bind("sourceRunId", command.sourceRunId())
            .bind("sourceRowId", source.sourceRowId())
            .bind("originRowId", source.originRowId())
            .bind("contentRevisionId", source.contentRevisionId())
            .bind("revisionNumber", source.revisionNumber())
            .bind("promptVersion", versions.promptVersion())
            .bind("rubricVersion", versions.rubricVersion())
            .bind("modelCapabilityVersion", versions.modelCapabilityProfileVersion())
            .bind("modelFingerprint", versions.modelFingerprint())
            .bind("configFingerprint", command.pinnedEvaluator().configFingerprint())
            .bind("approvalId", command.approvalId())
            .bind("idempotencyKeyHash", rowKeyHash)
            .bind("requestFingerprint", rowFingerprint)
            .bind("displayMetrics", source.displayMetricsJson())
            .bind("requiresHumanReview", source.requiresHumanReview())
            .bind("createdBy", command.actorId())
            .bind("createdAt", createdAt)
            .fetch().rowsUpdated()
            .flatMap(inserted -> inserted == 1 ? Mono.empty()
                : Mono.error(new IllegalStateException(
                    "evaluator rerun anchor insert did not affect one row"
                )))
            .then();
    }

    private Mono<Boolean> updateTerminalTarget(
        ClaimedTarget target,
        String status,
        String failureCode,
        Instant completedAt,
        Json result
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_evaluator_rerun_targets
                   SET status = :status,
                       lease_owner = NULL, lease_token = NULL,
                       lease_expires_at = NULL,
                       result_envelope_json = CAST(:result AS jsonb),
                       failure_code = :failureCode,
                       completed_at = :completedAt,
                       version = version + 1
                 WHERE id = :targetId AND operation_id = :operationId
                   AND project_id = :projectId AND source_run_id = :sourceRunId
                   AND status = 'RUNNING' AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > :completedAt
                   AND retention_deadline > :completedAt
                   AND EXISTS (
                       SELECT 1
                         FROM push_evaluator_rerun_operations operation
                         JOIN push_semantic_execution_approvals approval
                           ON approval.id = operation.approval_id
                          AND approval.project_id = operation.project_id
                          AND approval.run_id = operation.source_run_id
                        WHERE operation.id = push_evaluator_rerun_targets.operation_id
                          AND operation.project_id = push_evaluator_rerun_targets.project_id
                          AND operation.source_run_id = push_evaluator_rerun_targets.source_run_id
                          AND operation.status = 'RUNNING'
                          AND approval.evaluation_subject_type = 'EVALUATOR_RERUN'
                          AND approval.evaluation_subject_id = operation.id
                          AND approval.status = 'ACTIVE'
                          AND approval.expires_at > :completedAt
                   )
                """)
            .bind("status", status)
            .bind("completedAt", completedAt)
            .bind("targetId", target.targetId())
            .bind("operationId", target.operationId())
            .bind("projectId", target.projectId())
            .bind("sourceRunId", target.sourceRunId())
            .bind("leaseOwner", target.leaseOwner())
            .bind("leaseToken", target.leaseToken());
        statement = failureCode == null
            ? statement.bindNull("failureCode", String.class)
            : statement.bind("failureCode", failureCode);
        statement = result == null
            ? statement.bindNull("result", String.class)
            : statement.bind("result", result);
        return statement.fetch().rowsUpdated().map(updated -> updated == 1);
    }

    private Mono<Void> terminalizeAnchor(
        ClaimedTarget target,
        String status,
        String failureCode,
        Instant completedAt
    ) {
        String rowStatus = "COMPLETED".equals(status) ? "COMPLETED" : "FAILED";
        String semanticState = "COMPLETED".equals(status) ? "COMPLETED" : "FAILED";
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_row_evaluations evaluation
                   SET status = :status,
                       semantic_state = :semanticState,
                       attempt_count = evaluation.attempt_count + 1,
                       version = evaluation.version + 1,
                       failure_code = :failureCode,
                       completed_at = :completedAt
                  FROM push_evaluator_rerun_targets target
                 WHERE target.id = :targetId
                   AND target.operation_id = :operationId
                   AND target.project_id = :projectId
                   AND target.source_run_id = :sourceRunId
                   AND target.status = :targetStatus
                   AND target.completed_at = :completedAt
                   AND evaluation.id = target.id
                   AND evaluation.execution_kind = 'EVALUATOR_RERUN'
                   AND evaluation.status = 'EVALUATING'
                """)
            .bind("status", rowStatus)
            .bind("semanticState", semanticState)
            .bind("completedAt", completedAt)
            .bind("targetStatus", status)
            .bind("targetId", target.targetId())
            .bind("operationId", target.operationId())
            .bind("projectId", target.projectId())
            .bind("sourceRunId", target.sourceRunId());
        statement = failureCode == null
            ? statement.bindNull("failureCode", String.class)
            : statement.bind("failureCode", failureCode);
        return statement.fetch().rowsUpdated()
            .flatMap(updated -> updated == 1 ? Mono.empty()
                : Mono.error(new IllegalStateException(
                    "evaluator rerun target anchor terminal update was rejected"
                )))
            .then();
    }

    private Mono<Void> terminalizeExpiredAnchor(ExpiredTarget target) {
        return database.sql("""
                UPDATE push_row_evaluations evaluation
                   SET status = 'FAILED',
                       semantic_state = 'FAILED',
                       attempt_count = evaluation.attempt_count + 1,
                       version = evaluation.version + 1,
                       failure_code = :failureCode,
                       completed_at = :completedAt
                  FROM push_evaluator_rerun_targets rerun_target
                 WHERE rerun_target.id = :targetId
                   AND rerun_target.operation_id = :operationId
                   AND rerun_target.project_id = :projectId
                   AND rerun_target.source_run_id = :sourceRunId
                   AND rerun_target.status = 'FAILED'
                   AND rerun_target.failure_code = :failureCode
                   AND rerun_target.completed_at = :completedAt
                   AND evaluation.id = rerun_target.id
                   AND evaluation.project_id = rerun_target.project_id
                   AND evaluation.source_run_id = rerun_target.source_run_id
                   AND evaluation.execution_kind = 'EVALUATOR_RERUN'
                   AND evaluation.status = 'EVALUATING'
                """)
            .bind("targetId", target.targetId())
            .bind("operationId", target.operationId())
            .bind("projectId", target.projectId())
            .bind("sourceRunId", target.sourceRunId())
            .bind("failureCode", target.failureCode())
            .bind("completedAt", target.completedAt())
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1 ? Mono.empty()
                : Mono.error(new IllegalStateException(
                    "expired evaluator rerun anchor terminal update was rejected"
                )))
            .then();
    }

    private Mono<Void> updateOperationCounters(
        UUID operationId,
        UUID projectId,
        UUID sourceRunId,
        String terminalTargetStatus,
        Instant completedAt
    ) {
        return database.sql("""
                UPDATE push_evaluator_rerun_operations operation
                   SET completed_count = operation.completed_count
                           + CASE WHEN :terminalTargetStatus = 'COMPLETED' THEN 1 ELSE 0 END,
                       failed_count = operation.failed_count
                           + CASE WHEN :terminalTargetStatus = 'FAILED' THEN 1 ELSE 0 END,
                       status = CASE
                           WHEN operation.completed_count + operation.failed_count + 1
                               < operation.target_count
                               THEN 'RUNNING'
                           WHEN operation.failed_count
                               + CASE WHEN :terminalTargetStatus = 'FAILED' THEN 1 ELSE 0 END = 0
                               THEN 'COMPLETED'
                           WHEN operation.completed_count
                               + CASE WHEN :terminalTargetStatus = 'COMPLETED' THEN 1 ELSE 0 END = 0
                               THEN 'FAILED'
                           ELSE 'PARTIAL'
                       END,
                       completed_at = CASE
                           WHEN operation.completed_count + operation.failed_count + 1
                               = operation.target_count
                               THEN :completedAt
                           ELSE NULL
                       END
                 WHERE operation.id = :operationId
                   AND operation.project_id = :projectId
                   AND operation.source_run_id = :sourceRunId
                   AND operation.status IN ('QUEUED', 'RUNNING')
                   AND operation.completed_count + operation.failed_count
                       < operation.target_count
                """)
            .bind("operationId", operationId)
            .bind("projectId", projectId)
            .bind("sourceRunId", sourceRunId)
            .bind("terminalTargetStatus", terminalTargetStatus)
            .bind("completedAt", completedAt)
            .fetch().rowsUpdated()
            .flatMap(updated -> updated == 1 ? Mono.empty()
                : Mono.error(new IllegalStateException(
                    "evaluator rerun operation counters could not be advanced"
                )))
            .then();
    }

    private static String operationSelect() {
        return """
            SELECT operation.id, operation.source_run_id,
                   operation.evaluator_code, operation.target_kind,
                   operation.status, operation.target_count,
                   operation.completed_count, operation.failed_count,
                   operation.pinned_evaluator_version_id,
                   operation.completed_at, operation.request_fingerprint
              FROM push_evaluator_rerun_operations operation
            """;
    }

    private static Operation mapOperation(io.r2dbc.spi.Row row) {
        return new Operation(
            required(row, "id", UUID.class),
            required(row, "source_run_id", UUID.class),
            required(row, "evaluator_code", String.class),
            new com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Target(
                com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.TargetKind
                    .valueOf(required(row, "target_kind", String.class))
            ),
            com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Status
                .valueOf(required(row, "status", String.class)),
            required(row, "target_count", Integer.class),
            required(row, "completed_count", Integer.class),
            required(row, "failed_count", Integer.class),
            required(row, "pinned_evaluator_version_id", UUID.class),
            nullableInstant(row.get("completed_at"))
        );
    }

    private static ClaimedTarget mapClaimedTarget(io.r2dbc.spi.Row row) {
        return new ClaimedTarget(
            required(row, "operation_id", UUID.class),
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "source_run_id", UUID.class),
            required(row, "source_row_id", UUID.class),
            required(row, "source_row_evaluation_id", UUID.class),
            required(row, "content_revision_id", UUID.class),
            required(row, "content_artifact_locator", String.class),
            required(row, "content_hash", String.class),
            required(row, "row_number", Integer.class),
            required(row, "evaluator_code", String.class),
            required(row, "pinned_evaluator_version_id", UUID.class),
            required(row, "pinned_evaluator_version", Integer.class),
            required(row, "definition_digest", String.class),
            required(row, "approval_id", UUID.class),
            required(row, "config_fingerprint", String.class),
            instant(row.get("retention_deadline")),
            required(row, "attempt_number", Integer.class),
            required(row, "lease_owner", String.class),
            required(row, "lease_token", UUID.class),
            instant(row.get("lease_expires_at"))
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Cannot encode evaluator rerun metadata", error
            );
        }
    }

    private <T> T readJson(Object raw, Class<T> type) {
        try {
            String value = raw instanceof Json json ? json.asString()
                : raw instanceof String string ? string
                : mapper.writeValueAsString(raw);
            return mapper.readValue(value, type);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Cannot read persisted evaluator rerun metadata", error
            );
        }
    }

    private static String jsonText(io.r2dbc.spi.Row row, String name) {
        Object value = row.get(name);
        if (value instanceof Json json) return json.asString();
        if (value instanceof String string) return string;
        throw new IllegalStateException("Persisted JSON metadata is unavailable");
    }

    private static <T> T required(io.r2dbc.spi.Row row, String name, Class<T> type) {
        T value = row.get(name, type);
        if (value == null) throw new IllegalStateException(
            "Required evaluator rerun database field is null: " + name
        );
        return value;
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        return Long.parseLong(String.valueOf(value));
    }

    private static double doubleValue(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        return Double.parseDouble(String.valueOf(value));
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant timestamp) return timestamp;
        if (value instanceof OffsetDateTime timestamp) return timestamp.toInstant();
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant();
        throw new IllegalStateException("Required evaluator rerun timestamp is unavailable");
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : instant(value);
    }

    private static Duration positive(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static String required(String value, String name, int limit) {
        String result = value == null ? null : value.trim();
        if (result == null || result.isEmpty() || result.length() > limit
            || result.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return result;
    }

    private static String safeFailureCode(String value) {
        return value != null && value.matches("[A-Z0-9_]{1,80}")
            ? value : "EVALUATOR_RERUN_WORKER_FAILURE";
    }

    private static String sha256(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static PushQualityFailure conflict(String code) {
        return new PushQualityFailure(CONFLICT, code);
    }

    private record ReplayRow(Operation operation, String requestFingerprint) { }

    private record ExpiredTarget(
        UUID targetId,
        UUID operationId,
        UUID projectId,
        UUID sourceRunId,
        String failureCode,
        Instant completedAt
    ) { }

    private record SourceTarget(
        UUID sourceRowId,
        UUID originRowId,
        int rowNumber,
        UUID sourceRowEvaluationId,
        int auditRowCount,
        UUID contentRevisionId,
        int revisionNumber,
        String artifactLocator,
        String contentHash,
        Instant retentionDeadline,
        String displayMetricsJson,
        boolean requiresHumanReview
    ) { }
}
