package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .BatchCommitReceipt;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .FencedBatchCommitter;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts
        .StagedEvaluationBatch;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL adapter for the short, lease-fenced set-based promotion. */
final class PostgresPushFencedEvaluationBatchCommitter
        implements FencedBatchCommitter {

    private final DatabaseClient database;

    PostgresPushFencedEvaluationBatchCommitter(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<BatchCommitReceipt> promote(StagedEvaluationBatch batch) {
        Objects.requireNonNull(batch, "batch");
        return database.sql("""
                        SELECT batch_id, project_id, run_id,
                               previous_checkpoint, next_checkpoint,
                               promoted_rows, replay, lock_wait_millis,
                               transaction_millis, lease_remaining_millis,
                               promoted_at
                          FROM promote_push_evaluation_batch(:batchId)
                        """)
                .bind("batchId", batch.batchId())
                .map((row, metadata) -> new BatchCommitReceipt(
                        row.get("batch_id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("run_id", UUID.class),
                        number(row.get("previous_checkpoint")),
                        number(row.get("next_checkpoint")),
                        number(row.get("promoted_rows")),
                        Boolean.TRUE.equals(row.get("replay", Boolean.class)),
                        millis(row.get("lock_wait_millis")),
                        millis(row.get("transaction_millis")),
                        millis(row.get("lease_remaining_millis")),
                        instant(row.get("promoted_at"))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Evaluation batch promotion returned no receipt"
                )));
    }

    private static int number(Object value) {
        return ((Number) value).intValue();
    }

    private static Duration millis(Object value) {
        return Duration.ofMillis(Math.max(0, ((Number) value).longValue()));
    }

    private static Instant instant(Object value) {
        if (value instanceof OffsetDateTime timestamp) {
            return timestamp.toInstant();
        }
        return (Instant) value;
    }
}
