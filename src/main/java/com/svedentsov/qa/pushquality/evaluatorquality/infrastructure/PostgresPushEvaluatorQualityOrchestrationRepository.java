package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityOrchestrationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RunSlotStatus;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL lease/fencing ledger for comparison evidence execution. */
@Repository
public class PostgresPushEvaluatorQualityOrchestrationRepository
    implements PushEvaluatorQualityOrchestrationPort {

    private static final String ACTIVE_COMPARISON_STATUSES = """
        'RUN_SLOTS_RESERVED', 'EVIDENCE_RUNS_QUEUED', 'EVIDENCE_RUNNING'
        """;

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityOrchestrationRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<RunSlot> claimNextReserved(
        String workerId,
        Instant now,
        Instant leaseExpiresAt
    ) {
        return database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT slot.id
                      FROM push_evaluator_quality_comparison_run_slots slot
                      JOIN push_evaluator_quality_comparisons comparison
                        ON comparison.id = slot.comparison_id
                       AND comparison.project_id = slot.project_id
                       AND comparison.evaluator_code = slot.evaluator_code
                     WHERE slot.status = 'RESERVED'
                       AND comparison.status IN (%s)
                       AND (
                           slot.lease_expires_at IS NULL
                           OR slot.lease_expires_at <= :now
                       )
                     ORDER BY slot.updated_at, slot.id
                     FOR UPDATE OF slot SKIP LOCKED
                     LIMIT 1
                ), updated AS (
                    UPDATE push_evaluator_quality_comparison_run_slots slot
                       SET lease_owner = :workerId,
                           lease_expires_at = :leaseExpiresAt,
                           fencing_token = slot.fencing_token + 1,
                           aggregate_revision = slot.aggregate_revision + 1,
                           updated_at = :now
                      FROM candidate
                     WHERE slot.id = candidate.id
                    RETURNING slot.*
                )
                SELECT * FROM updated
                """.formatted(ACTIVE_COMPARISON_STATUSES))
            .bind("workerId", requiredWorker(workerId))
            .bind("now", at(now))
            .bind("leaseExpiresAt", at(leaseExpiresAt))
            .map((row, ignored) -> slot(row))
            .one();
    }

    @Override
    public Mono<RunSlot> bindRun(
        UUID slotId,
        long fencingToken,
        String workerId,
        UUID runId,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparison_run_slots slot
                   SET status = 'QUEUED',
                       test_run_id = :runId,
                       lease_owner = NULL,
                       lease_expires_at = NULL,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE slot.id = :slotId
                   AND slot.status = 'RESERVED'
                   AND slot.fencing_token = :fencingToken
                   AND slot.lease_owner = :workerId
                   AND slot.lease_expires_at > :now
                RETURNING slot.*
                """)
            .bind("runId", runId)
            .bind("now", at(now))
            .bind("slotId", slotId)
            .bind("fencingToken", fencingToken)
            .bind("workerId", requiredWorker(workerId))
            .map((row, ignored) -> slot(row))
            .one();
    }

    @Override
    public Mono<RunSlot> failLaunch(
        UUID slotId,
        long fencingToken,
        String workerId,
        String failureCode,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparison_run_slots slot
                   SET status = 'FAILED',
                       failure_code = :failureCode,
                       lease_owner = NULL,
                       lease_expires_at = NULL,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE slot.id = :slotId
                   AND slot.status = 'RESERVED'
                   AND slot.fencing_token = :fencingToken
                   AND slot.lease_owner = :workerId
                RETURNING slot.*
                """)
            .bind("failureCode", safeFailure(failureCode))
            .bind("now", at(now))
            .bind("slotId", slotId)
            .bind("fencingToken", fencingToken)
            .bind("workerId", requiredWorker(workerId))
            .map((row, ignored) -> slot(row))
            .one();
    }

    @Override
    public Mono<RunSlot> refreshNextActiveSlot(Instant now) {
        return database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT slot.id, slot.status AS slot_status,
                           run.status AS run_status,
                           run.failure_code AS run_failure_code
                      FROM push_evaluator_quality_comparison_run_slots slot
                      JOIN push_evaluator_quality_comparisons comparison
                        ON comparison.id = slot.comparison_id
                       AND comparison.project_id = slot.project_id
                       AND comparison.evaluator_code = slot.evaluator_code
                      JOIN push_quality_dataset_test_runs run
                        ON run.id = slot.test_run_id
                       AND run.project_id = slot.project_id
                       AND run.dataset_id = slot.dataset_id
                       AND run.dataset_revision_id = slot.dataset_revision_id
                     WHERE comparison.status IN (%s)
                       AND (
                           slot.status = 'QUEUED'
                           AND run.status IN (
                               'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED'
                           )
                           OR slot.status = 'RUNNING'
                           AND run.status IN ('COMPLETED', 'PARTIAL', 'FAILED')
                       )
                     ORDER BY slot.updated_at, slot.id
                     FOR UPDATE OF slot SKIP LOCKED
                     LIMIT 1
                ), updated AS (
                    UPDATE push_evaluator_quality_comparison_run_slots slot
                       SET status = CASE
                               WHEN candidate.run_status IN ('PARTIAL', 'FAILED')
                                   THEN 'FAILED'
                               WHEN candidate.slot_status = 'QUEUED'
                                   THEN 'RUNNING'
                               ELSE 'COMPLETED'
                           END,
                           failure_code = CASE
                               WHEN candidate.run_status IN ('PARTIAL', 'FAILED')
                                   THEN COALESCE(
                                       candidate.run_failure_code,
                                       'DATASET_TEST_RUN_' || candidate.run_status
                                   )
                               ELSE NULL
                           END,
                           lease_owner = NULL,
                           lease_expires_at = NULL,
                           aggregate_revision = slot.aggregate_revision + 1,
                           updated_at = :now
                      FROM candidate
                     WHERE slot.id = candidate.id
                    RETURNING slot.*
                )
                SELECT * FROM updated
                """.formatted(ACTIVE_COMPARISON_STATUSES))
            .bind("now", at(now))
            .map((row, ignored) -> slot(row))
            .one();
    }

    @Override
    public Mono<UUID> advanceNextComparison(Instant now) {
        return advanceComparison(null, now);
    }

    @Override
    public Mono<Void> reconcileComparison(UUID comparisonId, Instant now) {
        return Flux.range(0, 4)
            .concatMap(ignored -> advanceComparison(comparisonId, now))
            .then()
            .as(transactions::transactional);
    }

    private Mono<UUID> advanceComparison(UUID comparisonId, Instant now) {
        String idPredicate = comparisonId == null
            ? ""
            : "AND comparison.id = :comparisonId";
        var query = database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT comparison.id, comparison.status,
                           stats.total_slots, stats.reserved_slots,
                           stats.queued_slots, stats.running_slots,
                           stats.completed_slots, stats.failed_slots,
                           stats.cancelled_slots, stats.failure_code
                      FROM push_evaluator_quality_comparisons comparison
                      CROSS JOIN LATERAL (
                          SELECT count(*)::INTEGER AS total_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'RESERVED'
                                 )::INTEGER AS reserved_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'QUEUED'
                                 )::INTEGER AS queued_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'RUNNING'
                                 )::INTEGER AS running_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'COMPLETED'
                                 )::INTEGER AS completed_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'FAILED'
                                 )::INTEGER AS failed_slots,
                                 count(*) FILTER (
                                     WHERE slot.status = 'CANCELLED'
                                 )::INTEGER AS cancelled_slots,
                                 min(slot.failure_code) FILTER (
                                     WHERE slot.status = 'FAILED'
                                 ) AS failure_code
                            FROM push_evaluator_quality_comparison_run_slots slot
                           WHERE slot.comparison_id = comparison.id
                      ) stats
                     WHERE comparison.status IN (%s)
                       %s
                       AND (
                           stats.failed_slots > 0
                           OR stats.cancelled_slots > 0
                           OR comparison.status = 'RUN_SLOTS_RESERVED'
                               AND stats.total_slots > 0
                               AND stats.reserved_slots = 0
                           OR comparison.status = 'EVIDENCE_RUNS_QUEUED'
                               AND stats.running_slots + stats.completed_slots > 0
                           OR comparison.status = 'EVIDENCE_RUNNING'
                               AND stats.total_slots > 0
                               AND stats.completed_slots = stats.total_slots
                       )
                     ORDER BY comparison.updated_at, comparison.id
                     FOR UPDATE OF comparison SKIP LOCKED
                     LIMIT 1
                ), target AS (
                    SELECT candidate.*,
                           CASE
                               WHEN failed_slots > 0 THEN 'FAILED'
                               WHEN cancelled_slots > 0 THEN 'CANCELLED'
                               WHEN status = 'RUN_SLOTS_RESERVED'
                                   THEN 'EVIDENCE_RUNS_QUEUED'
                               WHEN status = 'EVIDENCE_RUNS_QUEUED'
                                   THEN 'EVIDENCE_RUNNING'
                               ELSE 'OBSERVATIONS_PROJECTING'
                           END AS next_status
                      FROM candidate
                )
                UPDATE push_evaluator_quality_comparisons comparison
                   SET status = target.next_status,
                       failure_code = CASE
                           WHEN target.next_status = 'FAILED'
                               THEN COALESCE(
                                   target.failure_code,
                                   'EVIDENCE_RUN_FAILED'
                               )
                           ELSE comparison.failure_code
                       END,
                       aggregate_revision = comparison.aggregate_revision + 1,
                       updated_at = :now
                  FROM target
                 WHERE comparison.id = target.id
                RETURNING comparison.id
                """.formatted(ACTIVE_COMPARISON_STATUSES, idPredicate))
            .bind("now", at(now));
        if (comparisonId != null) {
            query = query.bind("comparisonId", comparisonId);
        }
        return query
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
    }

    private static RunSlot slot(Row row) {
        OffsetDateTime lease = row.get("lease_expires_at", OffsetDateTime.class);
        return new RunSlot(
            required(row, "id", UUID.class),
            required(row, "comparison_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            EvidenceSource.valueOf(required(row, "source_type", String.class)),
            ComparisonSide.valueOf(required(row, "side", String.class)),
            required(row, "dataset_id", UUID.class),
            required(row, "dataset_revision_id", UUID.class),
            required(row, "profile_publication_id", UUID.class),
            required(row, "evaluator_version_id", UUID.class),
            required(row, "evaluator_version_number", Integer.class),
            required(row, "artifact_digest", String.class),
            required(row, "request_fingerprint", String.class),
            required(row, "idempotency_key_hash", String.class),
            RunSlotStatus.valueOf(required(row, "status", String.class)),
            row.get("test_run_id", UUID.class),
            row.get("lease_owner", String.class),
            lease == null ? null : lease.toInstant(),
            required(row, "fencing_token", Long.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "attempt", Integer.class),
            row.get("failure_code", String.class)
        );
    }

    private static String requiredWorker(String workerId) {
        String value = Objects.requireNonNull(workerId, "workerId").trim();
        if (value.isEmpty() || value.length() > 255) {
            throw new IllegalArgumentException("invalid workerId");
        }
        return value;
    }

    private static String safeFailure(String failureCode) {
        String value = failureCode == null ? "EVIDENCE_RUN_LAUNCH_FAILED"
            : failureCode.trim();
        return value.matches("[A-Z][A-Z0-9_]{2,119}")
            ? value : "EVIDENCE_RUN_LAUNCH_FAILED";
    }

    private static OffsetDateTime at(Instant value) {
        return Objects.requireNonNull(value, "instant").atOffset(ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
