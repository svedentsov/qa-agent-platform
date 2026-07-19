package com.svedentsov.qa.orchestration.runtime.source.ingestion;

import com.svedentsov.qa.orchestration.durability.metrics.DurableQueueName;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueInspection;
import com.svedentsov.qa.orchestration.durability.monitoring.DurableQueueSnapshotProbe;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;

/** Aggregates source ingestion work and immutable stage receipts without exposing record data. */
@Component
class SourceIngestionQueueProbe implements DurableQueueSnapshotProbe {

    private static final String INSPECTION_SQL = """
            SELECT
                COUNT(*) FILTER (
                    WHERE outbox.status IN ('PENDING', 'RETRY_WAIT')
                      AND outbox.available_at <= :observedAt
                ) AS ready_depth,
                MIN(outbox.available_at) FILTER (
                    WHERE outbox.status IN ('PENDING', 'RETRY_WAIT')
                      AND outbox.available_at <= :observedAt
                ) AS ready_oldest_at,
                COUNT(*) FILTER (
                    WHERE outbox.status = 'RETRY_WAIT'
                      AND outbox.available_at > :observedAt
                ) AS retry_wait_depth,
                MIN(outbox.updated_at) FILTER (
                    WHERE outbox.status = 'RETRY_WAIT'
                      AND outbox.available_at > :observedAt
                ) AS retry_wait_oldest_at,
                COUNT(*) FILTER (WHERE outbox.status = 'CLAIMED') AS claimed_depth,
                MIN(outbox.claimed_at) FILTER (
                    WHERE outbox.status = 'CLAIMED'
                ) AS claimed_oldest_at,
                COUNT(*) FILTER (WHERE outbox.status = 'COMPLETED') AS completed_depth,
                MIN(outbox.completed_at) FILTER (
                    WHERE outbox.status = 'COMPLETED'
                ) AS completed_oldest_at,
                COUNT(*) FILTER (WHERE outbox.status = 'DEAD_LETTER') AS isolated_depth,
                MIN(outbox.dead_lettered_at) FILTER (
                    WHERE outbox.status = 'DEAD_LETTER'
                ) AS isolated_oldest_at,
                COUNT(*) FILTER (
                    WHERE outbox.status = 'CLAIMED'
                      AND outbox.lease_expires_at <= :observedAt
                ) AS expired_leases,
                COUNT(*) FILTER (
                    WHERE outbox.status = 'COMPLETED'
                      AND (
                          (
                              outbox.stage = 'EXTRACTION'
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM agent_source_extraction_results extraction_receipt
                                  WHERE extraction_receipt.extraction_event_id = outbox.event_id
                              )
                          )
                          OR (
                              outbox.stage = 'INDEXING'
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM agent_source_indexing_receipts indexing_receipt
                                  WHERE indexing_receipt.indexing_event_id = outbox.event_id
                              )
                          )
                      )
                ) AS missing_receipts
            FROM agent_source_ingestion_outbox outbox
            """;

    private final DatabaseClient databaseClient;

    SourceIngestionQueueProbe(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public DurableQueueName queue() {
        return DurableQueueName.SOURCE_INGESTION;
    }

    @Override
    public Mono<DurableQueueInspection> inspect(Instant observedAt) {
        Instant observation = Objects.requireNonNull(observedAt, "observedAt");
        return databaseClient.sql(INSPECTION_SQL)
                .bind("observedAt", observation)
                .map((row, metadata) -> aggregate(row))
                .one()
                .map(aggregate -> SourceIngestionQueueProbeMapper.map(aggregate, observation));
    }

    private static SourceIngestionQueueProbeMapper.Aggregate aggregate(Row row) {
        return new SourceIngestionQueueProbeMapper.Aggregate(
                count(row, "ready_depth"),
                instant(row, "ready_oldest_at"),
                count(row, "retry_wait_depth"),
                instant(row, "retry_wait_oldest_at"),
                count(row, "claimed_depth"),
                instant(row, "claimed_oldest_at"),
                count(row, "completed_depth"),
                instant(row, "completed_oldest_at"),
                count(row, "isolated_depth"),
                instant(row, "isolated_oldest_at"),
                count(row, "expired_leases"),
                count(row, "missing_receipts")
        );
    }

    private static long count(Row row, String column) {
        Long value = row.get(column, Long.class);
        return value == null ? 0L : value;
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
