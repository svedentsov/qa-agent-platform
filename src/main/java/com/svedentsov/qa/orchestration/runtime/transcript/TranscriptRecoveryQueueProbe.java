package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueSnapshotProbe;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Read-only aggregate view of runs eligible for durable transcript recovery. */
@Component
class TranscriptRecoveryQueueProbe implements DurableQueueSnapshotProbe {

    static final Duration STALE_AFTER = Duration.ofSeconds(300);
    static final String QUERY = """
            WITH event_sequences AS (
                SELECT event.run_id, coalesce(max(event.sequence), 0) AS max_sequence
                FROM agent_runtime_native_events event
                GROUP BY event.run_id
            )
            SELECT
                count(*) FILTER (
                    WHERE run.status IN ('RUNNING', 'RESUME_PENDING')
                      AND run.updated_at <= :staleBefore
                      AND (run.lease_expires_at IS NULL
                           OR run.lease_expires_at <= :observedAt)
                ) AS ready_depth,
                min(run.updated_at) FILTER (
                    WHERE run.status IN ('RUNNING', 'RESUME_PENDING')
                      AND run.updated_at <= :staleBefore
                      AND (run.lease_expires_at IS NULL
                           OR run.lease_expires_at <= :observedAt)
                ) AS ready_oldest_at,
                count(*) FILTER (
                    WHERE run.status = 'RESUME_PENDING'
                      AND run.lease_expires_at > :observedAt
                ) AS claimed_depth,
                min(run.updated_at) FILTER (
                    WHERE run.status = 'RESUME_PENDING'
                      AND run.lease_expires_at > :observedAt
                ) AS claimed_oldest_at,
                count(*) FILTER (
                    WHERE run.status IN (
                        'COMPLETED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
                        'BUDGET_EXHAUSTED', 'TIMEOUT', 'CANCELLED',
                        'INCOMPLETE', 'FAILED'
                    )
                ) AS completed_depth,
                min(coalesce(run.terminal_at, run.updated_at)) FILTER (
                    WHERE run.status IN (
                        'COMPLETED', 'CONTROLLED_STOP', 'PROVIDER_ERROR',
                        'BUDGET_EXHAUSTED', 'TIMEOUT', 'CANCELLED',
                        'INCOMPLETE', 'FAILED'
                    )
                ) AS completed_oldest_at,
                count(*) FILTER (
                    WHERE run.status = 'RECOVERY_ACTION_REQUIRED'
                ) AS operator_action_depth,
                min(coalesce(run.terminal_at, run.updated_at)) FILTER (
                    WHERE run.status = 'RECOVERY_ACTION_REQUIRED'
                ) AS operator_action_oldest_at,
                count(*) FILTER (
                    WHERE run.lease_expires_at IS NOT NULL
                      AND run.lease_expires_at <= :observedAt
                ) AS expired_leases,
                count(*) FILTER (
                    WHERE run.next_sequence <> coalesce(event_checkpoint.max_sequence, 0)
                ) AS sequence_mismatches
            FROM agent_runtime_native_runs run
            LEFT JOIN event_sequences event_checkpoint
              ON event_checkpoint.run_id = run.run_id
            """;

    private final DatabaseClient databaseClient;
    private final TranscriptRecoveryQueueProbeRowMapper rowMapper =
            new TranscriptRecoveryQueueProbeRowMapper();

    TranscriptRecoveryQueueProbe(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public DurableQueueName queue() {
        return DurableQueueName.TRANSCRIPT_RECOVERY;
    }

    @Override
    public Mono<DurableQueueInspection> inspect(Instant observedAt) {
        Instant observed = Objects.requireNonNull(observedAt, "observedAt");
        return databaseClient.sql(QUERY)
                .bind("observedAt", observed)
                .bind("staleBefore", staleBefore(observed))
                .map((row, metadata) -> rowMapper.map(row, observed))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Transcript recovery queue aggregate query returned no row")));
    }

    private Instant staleBefore(Instant observedAt) {
        try {
            return observedAt.minus(STALE_AFTER);
        } catch (DateTimeException error) {
            return Instant.MIN;
        }
    }
}
