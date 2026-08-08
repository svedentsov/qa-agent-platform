package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.SemanticBudgetLedgerPort;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL implementation of the attempt-scoped semantic budget ledger.
 */
@Component
public final class PostgresSemanticBudgetLedgerAdapter
        implements SemanticBudgetLedgerPort {

    private final DatabaseClient database;

    public PostgresSemanticBudgetLedgerAdapter(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<ReservationDecision> reserve(
            ReservationCommand command
    ) {
        ReservationCommand required = Objects.requireNonNull(
                command,
                "command"
        );
        return database.sql("""
                        SELECT *
                          FROM reserve_push_semantic_budget_attempt_schema_aware(
                              :projectId,
                              :runId,
                              :rowEvaluationId,
                              :semanticBatchId,
                              :semanticExecutionId,
                              :attemptId,
                              :taskType,
                              :reservedInputTokens,
                              :reservedOutputTokens
                          )
                        """)
                .bind("projectId", required.projectId())
                .bind("runId", required.runId())
                .bind("rowEvaluationId", required.rowEvaluationId())
                .bind("semanticBatchId", required.semanticBatchId())
                .bind(
                        "semanticExecutionId",
                        required.semanticExecutionId()
                )
                .bind("attemptId", required.attemptId())
                .bind("taskType", required.taskType().name())
                .bind(
                        "reservedInputTokens",
                        required.reservedInputTokens()
                )
                .bind(
                        "reservedOutputTokens",
                        required.reservedOutputTokens()
                )
                .map(PostgresSemanticBudgetLedgerAdapter::mapDecision)
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic budget reservation returned no decision"
                )));
    }

    @Override
    public Mono<UsageWriteResult> recordUsage(
            UsageTelemetry telemetry
    ) {
        UsageTelemetry required = Objects.requireNonNull(
                telemetry,
                "telemetry"
        );
        return database.sql("""
                        SELECT *
                          FROM record_push_semantic_budget_usage(
                              :attemptId,
                              :inputTokens,
                              :outputTokens
                          )
                        """)
                .bind("attemptId", required.attemptId())
                .bind("inputTokens", required.inputTokens())
                .bind("outputTokens", required.outputTokens())
                .map((row, ignored) -> new UsageWriteResult(
                        required.attemptId(),
                        required(row, "input_tokens", Integer.class),
                        required(row, "output_tokens", Integer.class),
                        required(row, "replay", Boolean.class),
                        instant(required(
                                row,
                                "recorded_at",
                                OffsetDateTime.class
                        ))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "semantic usage write returned no result"
                )));
    }

    @Override
    public Mono<BudgetSnapshot> snapshot(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        return database.sql("""
                        SELECT scope.budget_started_at,
                               COUNT(reservation.attempt_id)::INTEGER
                                   AS run_reserved_calls,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.semantic_task_type =
                                       'CONFIGURABLE_EVALUATOR_EXECUTE'
                               )::INTEGER AS run_configurable_evaluator_calls,
                               COALESCE(SUM(
                                   reservation.reserved_tokens
                               ), 0)::BIGINT AS run_reserved_tokens,
                               COALESCE(SUM(
                                   reservation.actual_input_tokens
                               ), 0)::BIGINT AS run_actual_input_tokens,
                               COALESCE(SUM(
                                   reservation.actual_output_tokens
                               ), 0)::BIGINT AS run_actual_output_tokens,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.telemetry_recorded_at
                                       IS NOT NULL
                               )::INTEGER AS run_telemetry_attempts,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                               )::INTEGER AS row_reserved_calls,
                               COALESCE(SUM(
                                   reservation.reserved_tokens
                               ) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                               ), 0)::BIGINT AS row_reserved_tokens,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                                     AND reservation.semantic_task_type =
                                       'FINDING_VERIFY'
                               )::INTEGER AS row_verifier_calls,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                                     AND reservation.semantic_task_type =
                                       'REMEDIATION_PLAN'
                               )::INTEGER AS row_remediation_calls,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                                     AND reservation.semantic_task_type =
                                       'CONFIGURABLE_EVALUATOR_EXECUTE'
                               )::INTEGER AS row_configurable_evaluator_calls,
                               COALESCE(SUM(
                                   reservation.actual_input_tokens
                               ) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                               ), 0)::BIGINT AS row_actual_input_tokens,
                               COALESCE(SUM(
                                   reservation.actual_output_tokens
                               ) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                               ), 0)::BIGINT AS row_actual_output_tokens,
                               COUNT(reservation.attempt_id) FILTER (
                                   WHERE reservation.row_evaluation_id =
                                       :rowEvaluationId
                                     AND reservation.telemetry_recorded_at
                                       IS NOT NULL
                               )::INTEGER AS row_telemetry_attempts
                          FROM push_semantic_budget_scopes scope
                          LEFT JOIN push_semantic_budget_reservations
                              reservation
                            ON reservation.project_id = scope.project_id
                           AND reservation.run_id = scope.run_id
                         WHERE scope.project_id = :projectId
                           AND scope.run_id = :runId
                         GROUP BY scope.budget_started_at
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("rowEvaluationId", rowEvaluationId)
                .map(PostgresSemanticBudgetLedgerAdapter::mapSnapshot)
                .one();
    }

    private static ReservationDecision mapDecision(
            Row row,
            RowMetadata ignored
    ) {
        String decision = required(row, "decision", String.class);
        boolean accepted = "ACCEPTED".equals(decision);
        BudgetRejection rejection = accepted
                ? null
                : BudgetRejection.valueOf(decision);
        return new ReservationDecision(
                accepted,
                required(row, "replay", Boolean.class),
                rejection,
                mapSnapshot(row, ignored)
        );
    }

    private static BudgetSnapshot mapSnapshot(
            Row row,
            RowMetadata ignored
    ) {
        return new BudgetSnapshot(
                instant(required(
                        row,
                        "budget_started_at",
                        OffsetDateTime.class
                )),
                required(row, "run_reserved_calls", Integer.class),
                required(row, "run_configurable_evaluator_calls", Integer.class),
                required(row, "run_reserved_tokens", Long.class),
                required(row, "run_actual_input_tokens", Long.class),
                required(row, "run_actual_output_tokens", Long.class),
                required(row, "run_telemetry_attempts", Integer.class),
                required(row, "row_reserved_calls", Integer.class),
                required(row, "row_reserved_tokens", Long.class),
                required(row, "row_verifier_calls", Integer.class),
                required(row, "row_remediation_calls", Integer.class),
                required(
                        row,
                        "row_configurable_evaluator_calls",
                        Integer.class
                ),
                required(row, "row_actual_input_tokens", Long.class),
                required(row, "row_actual_output_tokens", Long.class),
                required(row, "row_telemetry_attempts", Integer.class)
        );
    }

    private static <T> T required(
            Row row,
            String column,
            Class<T> type
    ) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(
                    "required semantic budget column is missing: " + column
            );
        }
        return value;
    }

    private static Instant instant(OffsetDateTime value) {
        return value.toInstant();
    }
}
