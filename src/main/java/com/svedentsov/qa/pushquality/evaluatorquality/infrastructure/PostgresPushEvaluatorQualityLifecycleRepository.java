package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecyclePort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL CAS implementation for idempotent comparison cancel/retry. */
@Repository
public class PostgresPushEvaluatorQualityLifecycleRepository
    implements PushEvaluatorQualityLifecyclePort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityLifecycleRepository(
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
    public Mono<Boolean> exists(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    ) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM push_evaluator_quality_comparisons
                     WHERE id = :comparisonId
                       AND project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                ) AS found
                """)
            .bind("comparisonId", comparisonId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> required(row, "found", Boolean.class))
            .one();
    }

    @Override
    public Mono<LifecycleResult> execute(LifecycleCommand command) {
        return transactions.transactional(Mono.defer(() -> lock(command)
            .then(findReceipt(command))
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty())
            .flatMap(receipt -> {
                if (receipt.isPresent()) {
                    return receipt.get().requestHash().equals(
                        command.requestHash()
                    ) ? Mono.just(receipt.get().result().replayed())
                        : Mono.empty();
                }
                return lockComparison(command)
                    .flatMap(locked -> command.type()
                        == CommandType.COMPARISON_CANCEL
                        ? cancel(command, locked)
                        : retry(command, locked))
                    .flatMap(result -> insertReceipt(command, result)
                        .then(audit(command, result))
                        .then(outbox(command, result))
                        .thenReturn(result));
            })));
    }

    private Mono<Void> lock(LifecycleCommand command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-evaluator-quality-lifecycle:'
                    || :projectId::TEXT || ':' || :actorId || ':'
                    || :commandType || ':' || :idempotencyKeyHash,
                    744
                ))
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("commandType", command.type().name())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private record Receipt(String requestHash, LifecycleResult result) {
    }

    private Mono<Receipt> findReceipt(LifecycleCommand command) {
        return database.sql("""
                SELECT request_hash, response_json::TEXT AS response_json
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = :commandType
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("commandType", command.type().name())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "request_hash", String.class),
                readResult(required(row, "response_json", String.class))
            ))
            .one();
    }

    private record LockedComparison(
        ComparisonStatus status,
        long aggregateRevision
    ) {
    }

    private Mono<LockedComparison> lockComparison(LifecycleCommand command) {
        return database.sql("""
                SELECT status, aggregate_revision
                  FROM push_evaluator_quality_comparisons
                 WHERE id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                 FOR UPDATE
                """)
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .map((row, ignored) -> new LockedComparison(
                ComparisonStatus.valueOf(required(row, "status", String.class)),
                required(row, "aggregate_revision", Long.class)
            ))
            .one();
    }

    private Mono<LifecycleResult> cancel(
        LifecycleCommand command,
        LockedComparison comparison
    ) {
        if (comparison.status() == ComparisonStatus.CANCELLED) {
            return slotCount(command, "COMPLETED")
                .map(completed -> new LifecycleResult(
                    command.comparisonId(), ComparisonStatus.CANCELLED,
                    comparison.aggregateRevision(), completed, 0, false
                ));
        }
        if (comparison.status() == ComparisonStatus.READY
            || comparison.status() == ComparisonStatus.FAILED
            || comparison.status() == ComparisonStatus.STALE) {
            return Mono.empty();
        }
        Mono<Integer> completed = slotCount(command, "COMPLETED");
        Mono<Integer> cancelled = database.sql("""
                UPDATE push_evaluator_quality_comparison_run_slots
                   SET status = 'CANCELLED',
                       lease_owner = NULL,
                       lease_expires_at = NULL,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE comparison_id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status IN ('RESERVED', 'QUEUED', 'RUNNING', 'FAILED')
                """)
            .bind("now", at(command))
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .fetch().rowsUpdated().map(Long::intValue);
        return Mono.zip(completed, cancelled)
            .flatMap(counts -> database.sql("""
                    UPDATE push_evaluator_quality_comparisons
                       SET status = 'CANCELLED', failure_code = NULL,
                           aggregate_revision = aggregate_revision + 1,
                           updated_at = :now
                     WHERE id = :comparisonId
                       AND project_id = :projectId
                       AND evaluator_code = :evaluatorCode
                       AND aggregate_revision = :expectedRevision
                    RETURNING aggregate_revision
                    """)
                .bind("now", at(command))
                .bind("comparisonId", command.comparisonId())
                .bind("projectId", command.projectId())
                .bind("evaluatorCode", command.evaluatorCode())
                .bind("expectedRevision", comparison.aggregateRevision())
                .map((row, ignored) -> new LifecycleResult(
                    command.comparisonId(), ComparisonStatus.CANCELLED,
                    required(row, "aggregate_revision", Long.class),
                    counts.getT1(), counts.getT2(), false
                ))
                .one());
    }

    private Mono<LifecycleResult> retry(
        LifecycleCommand command,
        LockedComparison comparison
    ) {
        if (comparison.status() != ComparisonStatus.FAILED) {
            return Mono.empty();
        }
        Mono<Integer> completed = slotCount(command, "COMPLETED");
        Mono<Integer> retried = database.sql("""
                UPDATE push_evaluator_quality_comparison_run_slots
                   SET status = 'RESERVED', test_run_id = NULL,
                       lease_owner = NULL, lease_expires_at = NULL,
                       failure_code = NULL, attempt = attempt + 1,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE comparison_id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'FAILED'
                """)
            .bind("now", at(command))
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .fetch().rowsUpdated().map(Long::intValue);
        return Mono.zip(completed, retried)
            .flatMap(counts -> transitionRetry(
                command, comparison.aggregateRevision(), "VALIDATING"
            ).flatMap(validatingRevision -> transitionRetry(
                command, validatingRevision, "RUN_SLOTS_RESERVED"
            ).map(reservedRevision -> new LifecycleResult(
                command.comparisonId(), ComparisonStatus.RUN_SLOTS_RESERVED,
                reservedRevision, counts.getT1(), counts.getT2(), false
            ))));
    }

    private Mono<Long> transitionRetry(
        LifecycleCommand command,
        long expectedRevision,
        String status
    ) {
        return database.sql("""
                UPDATE push_evaluator_quality_comparisons
                   SET status = :status, failure_code = NULL,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND aggregate_revision = :expectedRevision
                RETURNING aggregate_revision
                """)
            .bind("status", status)
            .bind("now", at(command))
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            ))
            .one();
    }

    private Mono<Integer> slotCount(
        LifecycleCommand command,
        String status
    ) {
        return database.sql("""
                SELECT count(*)::INTEGER AS slot_count
                  FROM push_evaluator_quality_comparison_run_slots
                 WHERE comparison_id = :comparisonId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = :status
                """)
            .bind("comparisonId", command.comparisonId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("status", status)
            .map((row, ignored) -> required(row, "slot_count", Integer.class))
            .one();
    }

    private Mono<Void> insertReceipt(
        LifecycleCommand command,
        LifecycleResult result
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, :commandType,
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    :responseJson, :correlationId, :now
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("commandType", command.type().name())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestHash())
            .bind("resourceId", command.comparisonId())
            .bind("responseJson", Json.of(write(result)))
            .bind("correlationId", command.correlationId())
            .bind("now", at(command))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> audit(
        LifecycleCommand command,
        LifecycleResult result
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_audit_events (
                    id, project_id, evaluator_code, aggregate_type,
                    aggregate_id, action_code, actor_id, correlation_id,
                    safe_metadata, occurred_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, 'COMPARISON',
                    :comparisonId, :actionCode, :actorId, :correlationId,
                    :safeMetadata, :now
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("comparisonId", command.comparisonId())
            .bind("actionCode", command.type().name() + "_ACCEPTED")
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("safeMetadata", Json.of(write(java.util.Map.of(
                "aggregateRevision", result.aggregateRevision(),
                "completedSlotsReused", result.completedSlotsReused(),
                "slotsChanged", result.slotsChanged()
            ))))
            .bind("now", at(command))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> outbox(
        LifecycleCommand command,
        LifecycleResult result
    ) {
        String eventType = command.type() == CommandType.COMPARISON_CANCEL
            ? "COMPARISON_CANCELLED" : "COMPARISON_RETRY_REQUESTED";
        String fingerprint = com.svedentsov.qa.pushquality.evaluatorquality
            .application.PushEvaluatorQualityPolicyService.sha256Text(
                "push-evaluator-quality-lifecycle-event-v1:"
                    + command.comparisonId() + ":" + result.aggregateRevision()
                    + ":" + eventType
            );
        return database.sql("""
                INSERT INTO push_evaluator_quality_outbox (
                    id, aggregate_type, aggregate_id, aggregate_revision,
                    event_type, event_fingerprint, payload, status,
                    fencing_token, attempts, available_at, created_at, updated_at
                ) VALUES (
                    :id, 'COMPARISON', :comparisonId, :aggregateRevision,
                    :eventType, :eventFingerprint, :payload, 'PENDING',
                    0, 0, :now, :now, :now
                ) ON CONFLICT DO NOTHING
                """)
            .bind("id", UUID.randomUUID())
            .bind("comparisonId", command.comparisonId())
            .bind("aggregateRevision", result.aggregateRevision())
            .bind("eventType", eventType)
            .bind("eventFingerprint", fingerprint)
            .bind("payload", Json.of(write(java.util.Map.of(
                "projectId", command.projectId(),
                "evaluatorCode", command.evaluatorCode(),
                "comparisonId", command.comparisonId(),
                "status", result.status().name()
            ))))
            .bind("now", at(command))
            .fetch().rowsUpdated().then();
    }

    private LifecycleResult readResult(String value) {
        try {
            return mapper.readValue(value, LifecycleResult.class);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored evaluator quality lifecycle receipt is invalid", error
            );
        }
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception error) {
            throw new IllegalArgumentException(
                "Cannot encode evaluator quality lifecycle JSON", error
            );
        }
    }

    private static OffsetDateTime at(LifecycleCommand command) {
        return command.now().atOffset(ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }
}
