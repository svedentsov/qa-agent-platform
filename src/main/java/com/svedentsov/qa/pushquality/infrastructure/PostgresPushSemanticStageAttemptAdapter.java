package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticStageAttempt;
import com.svedentsov.qa.pushquality.application.PushSemanticStageAttemptPort;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * CAS persistence for semantic attempt identity and status transitions.
 */
@Component
public final class PostgresPushSemanticStageAttemptAdapter
        implements PushSemanticStageAttemptPort {

    private static final String COLUMNS = """
            id, semantic_batch_id, semantic_execution_id,
            row_evaluation_id, semantic_task_type, candidate_ref,
            attempt_number, status, model_fingerprint,
            prompt_version, rubric_version, output_schema_version,
            calibration_profile_version, input_fingerprint,
            output_fingerprint, failure_reason_code,
            input_tokens, output_tokens, latency_millis,
            started_at, completed_at
            """;

    private final DatabaseClient database;

    public PostgresPushSemanticStageAttemptAdapter(
            DatabaseClient database
    ) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<AttemptWriteResult> putQueuedIfAbsent(
            PushSemanticStageAttempt attempt
    ) {
        requireStatus(
                attempt,
                PushSemanticStageAttempt.AttemptStatus.QUEUED
        );
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                        INSERT INTO push_semantic_stage_attempts (
                            id, row_evaluation_id, semantic_batch_id,
                            semantic_task_type, candidate_ref,
                            attempt_number, status, model_fingerprint,
                            prompt_version, rubric_version,
                            output_schema_version,
                            calibration_profile_version,
                            semantic_execution_id, failure_reason_code,
                            input_fingerprint, output_fingerprint,
                            input_tokens, output_tokens, latency_millis,
                            started_at, completed_at
                        ) VALUES (
                            :id, :rowEvaluationId, :semanticBatchId,
                            :taskType, :candidateRef,
                            :attemptNumber, :status, :modelFingerprint,
                            :promptVersion, :rubricVersion,
                            :outputSchemaVersion,
                            :calibrationProfileVersion,
                            :semanticExecutionId, NULL,
                            :inputFingerprint, NULL,
                            0, 0, 0, :startedAt, NULL
                        )
                        ON CONFLICT (id) DO NOTHING
                        """)
                .bind("id", attempt.attemptId())
                .bind("rowEvaluationId", attempt.rowEvaluationId())
                .bind("semanticBatchId", attempt.semanticBatchId())
                .bind("taskType", attempt.taskType().name())
                .bind("attemptNumber", attempt.attemptNumber())
                .bind("status", attempt.status().name())
                .bind(
                        "modelFingerprint",
                        attempt.modelFingerprint()
                )
                .bind("promptVersion", attempt.promptVersion())
                .bind("rubricVersion", attempt.rubricVersion())
                .bind(
                        "outputSchemaVersion",
                        attempt.outputSchemaVersion()
                )
                .bind(
                        "calibrationProfileVersion",
                        attempt.calibrationProfileVersion()
                )
                .bind(
                        "semanticExecutionId",
                        attempt.semanticExecutionId()
                )
                .bind(
                        "inputFingerprint",
                        attempt.inputFingerprint()
                )
                .bind("startedAt", timestamp(attempt.startedAt()));
        insert = attempt.candidateRef() == null
                ? insert.bindNull("candidateRef", String.class)
                : insert.bind("candidateRef", attempt.candidateRef());
        return insert.fetch().rowsUpdated()
                .flatMap(inserted -> find(attempt.attemptId())
                        .switchIfEmpty(Mono.error(
                                persistenceFailure()
                        ))
                        .flatMap(stored ->
                                stored.sameImmutableIdentity(attempt)
                                ? Mono.just(new AttemptWriteResult(
                                stored,
                                inserted == 0
                        ))
                                : Mono.error(new IllegalStateException(
                                "semantic attempt idempotency mismatch"
                        ))));
    }

    @Override
    public Mono<PushSemanticStageAttempt> markRunning(
            PushSemanticStageAttempt running
    ) {
        requireStatus(
                running,
                PushSemanticStageAttempt.AttemptStatus.RUNNING
        );
        return database.sql("""
                        UPDATE push_semantic_stage_attempts
                           SET status = 'RUNNING',
                               started_at = :startedAt
                         WHERE id = :id
                           AND status = 'QUEUED'
                           AND semantic_batch_id = :semanticBatchId
                           AND semantic_execution_id =
                               :semanticExecutionId
                           AND input_fingerprint = :inputFingerprint
                        """)
                .bind("startedAt", timestamp(running.startedAt()))
                .bind("id", running.attemptId())
                .bind("semanticBatchId", running.semanticBatchId())
                .bind(
                        "semanticExecutionId",
                        running.semanticExecutionId()
                )
                .bind(
                        "inputFingerprint",
                        running.inputFingerprint()
                )
                .fetch()
                .rowsUpdated()
                .flatMap(ignored -> requireExactStored(running));
    }

    @Override
    public Mono<PushSemanticStageAttempt> finish(
            PushSemanticStageAttempt terminal
    ) {
        if (!terminal.status().terminal()) {
            return Mono.error(new IllegalArgumentException(
                    "semantic attempt must be terminal"
            ));
        }
        DatabaseClient.GenericExecuteSpec update = database.sql("""
                        UPDATE push_semantic_stage_attempts
                           SET status = :status,
                               failure_reason_code = :failureReason,
                               output_fingerprint = :outputFingerprint,
                               input_tokens = :inputTokens,
                               output_tokens = :outputTokens,
                               latency_millis = :latencyMillis,
                               completed_at = :completedAt
                         WHERE id = :id
                           AND status = 'RUNNING'
                           AND semantic_batch_id = :semanticBatchId
                           AND semantic_execution_id =
                               :semanticExecutionId
                           AND input_fingerprint = :inputFingerprint
                        """)
                .bind("status", terminal.status().name())
                .bind("inputTokens", terminal.inputTokens())
                .bind("outputTokens", terminal.outputTokens())
                .bind("latencyMillis", terminal.latencyMillis())
                .bind(
                        "completedAt",
                        timestamp(terminal.completedAt())
                )
                .bind("id", terminal.attemptId())
                .bind("semanticBatchId", terminal.semanticBatchId())
                .bind(
                        "semanticExecutionId",
                        terminal.semanticExecutionId()
                )
                .bind(
                        "inputFingerprint",
                        terminal.inputFingerprint()
                );
        update = terminal.failureReason() == null
                ? update.bindNull("failureReason", String.class)
                : update.bind(
                        "failureReason",
                        terminal.failureReason().name()
                );
        update = terminal.outputFingerprint() == null
                ? update.bindNull("outputFingerprint", String.class)
                : update.bind(
                        "outputFingerprint",
                        terminal.outputFingerprint()
                );
        return update.fetch().rowsUpdated()
                .flatMap(ignored -> requireExactStored(terminal));
    }

    @Override
    public Mono<PushSemanticStageAttempt> find(UUID attemptId) {
        Objects.requireNonNull(attemptId, "attemptId");
        return database.sql("""
                        SELECT %s
                          FROM push_semantic_stage_attempts
                         WHERE id = :id
                        """.formatted(COLUMNS))
                .bind("id", attemptId)
                .map(PostgresPushSemanticStageAttemptAdapter::map)
                .one();
    }

    private Mono<PushSemanticStageAttempt> requireExactStored(
            PushSemanticStageAttempt expected
    ) {
        PushSemanticStageAttempt normalized = normalizeForStorage(expected);
        return find(expected.attemptId())
                .switchIfEmpty(Mono.error(persistenceFailure()))
                .flatMap(stored -> stored.equals(normalized)
                        ? Mono.just(stored)
                        : Mono.error(new IllegalStateException(
                        "semantic attempt compare-and-set failed"
                )));
    }

    private static PushSemanticStageAttempt normalizeForStorage(
            PushSemanticStageAttempt attempt
    ) {
        return new PushSemanticStageAttempt(
                attempt.attemptId(),
                attempt.semanticBatchId(),
                attempt.semanticExecutionId(),
                attempt.rowEvaluationId(),
                attempt.taskType(),
                attempt.candidateRef(),
                attempt.attemptNumber(),
                attempt.status(),
                attempt.modelFingerprint(),
                attempt.promptVersion(),
                attempt.rubricVersion(),
                attempt.outputSchemaVersion(),
                attempt.calibrationProfileVersion(),
                attempt.inputFingerprint(),
                attempt.outputFingerprint(),
                attempt.failureReason(),
                attempt.inputTokens(),
                attempt.outputTokens(),
                attempt.latencyMillis(),
                databaseInstant(attempt.startedAt()),
                databaseInstant(attempt.completedAt())
        );
    }

    private static PushSemanticStageAttempt map(
            Row row,
            RowMetadata ignored
    ) {
        String failure = row.get("failure_reason_code", String.class);
        return new PushSemanticStageAttempt(
                required(row, "id", UUID.class),
                required(row, "semantic_batch_id", UUID.class),
                required(row, "semantic_execution_id", UUID.class),
                required(row, "row_evaluation_id", UUID.class),
                SemanticTaskType.valueOf(required(
                        row,
                        "semantic_task_type",
                        String.class
                )),
                row.get("candidate_ref", String.class),
                required(row, "attempt_number", Integer.class),
                PushSemanticStageAttempt.AttemptStatus.valueOf(required(
                        row,
                        "status",
                        String.class
                )),
                required(row, "model_fingerprint", String.class),
                required(row, "prompt_version", String.class),
                required(row, "rubric_version", String.class),
                required(row, "output_schema_version", String.class),
                required(
                        row,
                        "calibration_profile_version",
                        String.class
                ),
                required(row, "input_fingerprint", String.class),
                row.get("output_fingerprint", String.class),
                failure == null
                        ? null
                        : PushSemanticStageAttempt.FailureReason
                        .valueOf(failure),
                required(row, "input_tokens", Integer.class),
                required(row, "output_tokens", Integer.class),
                required(row, "latency_millis", Long.class),
                instant(required(
                        row,
                        "started_at",
                        OffsetDateTime.class
                )),
                instant(row.get("completed_at", OffsetDateTime.class))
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
                    "required semantic attempt column is missing"
            );
        }
        return value;
    }

    private static void requireStatus(
            PushSemanticStageAttempt attempt,
            PushSemanticStageAttempt.AttemptStatus expected
    ) {
        Objects.requireNonNull(attempt, "attempt");
        if (attempt.status() != expected) {
            throw new IllegalArgumentException(
                    "semantic attempt status is invalid"
            );
        }
    }

    private static OffsetDateTime timestamp(Instant value) {
        return databaseInstant(Objects.requireNonNull(value, "value"))
                .atOffset(ZoneOffset.UTC);
    }

    private static Instant databaseInstant(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static IllegalStateException persistenceFailure() {
        return new IllegalStateException(
                "semantic attempt persistence failed"
        );
    }
}
