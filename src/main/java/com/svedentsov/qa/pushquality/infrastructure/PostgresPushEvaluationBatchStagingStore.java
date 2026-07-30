package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStageCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .EvaluationBatchStagingStore;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .StagedEvaluationBatch;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL adapter for the immutable, non-publishing batch staging write. */
final class PostgresPushEvaluationBatchStagingStore
        implements EvaluationBatchStagingStore {

    private final DatabaseClient database;

    PostgresPushEvaluationBatchStagingStore(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<StagedEvaluationBatch> stage(
            EvaluationBatchStageCommand command
    ) {
        Objects.requireNonNull(command, "command");
        return database.sql("""
                        SELECT batch_id, project_id, run_id,
                               previous_checkpoint, next_checkpoint,
                               row_count, payload_hash, replay,
                               created_at, expires_at
                          FROM stage_push_evaluation_batch(
                              :batchId,
                              :projectId,
                              :runId,
                              :leaseOwner,
                              :leaseToken,
                              :previousCheckpoint,
                              :nextCheckpoint,
                              :rowCount,
                              :payloadHash,
                              CAST(:payload AS jsonb)
                          )
                        """)
                .bind("batchId", command.batchId())
                .bind("projectId", command.projectId())
                .bind("runId", command.runId())
                .bind("leaseOwner", command.leaseOwner())
                .bind("leaseToken", command.leaseToken())
                .bind("previousCheckpoint", command.previousCheckpoint())
                .bind("nextCheckpoint", command.nextCheckpoint())
                .bind("rowCount", command.rowCount())
                .bind("payloadHash", command.payloadHash())
                .bind("payload", Json.of(command.canonicalPayload()))
                .map((row, metadata) -> new StagedEvaluationBatch(
                        row.get("batch_id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        number(row.get("previous_checkpoint")),
                        number(row.get("next_checkpoint")),
                        number(row.get("row_count")),
                        row.get("payload_hash", String.class),
                        Boolean.TRUE.equals(row.get("replay", Boolean.class)),
                        instant(row.get("created_at")),
                        instant(row.get("expires_at"))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Evaluation batch staging returned no receipt"
                )));
    }

    private static int number(Object value) {
        return ((Number) value).intValue();
    }

    private static Instant instant(Object value) {
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        return (Instant) value;
    }
}
