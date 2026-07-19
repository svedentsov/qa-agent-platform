package com.svedentsov.qa.orchestration.conversation.projection;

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

/** Aggregates the conversation projection outbox and inbox without exposing record data. */
@Component
class ConversationProjectionQueueProbe implements DurableQueueSnapshotProbe {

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
                COUNT(*) FILTER (WHERE outbox.status = 'PUBLISHED') AS completed_depth,
                MIN(outbox.published_at) FILTER (
                    WHERE outbox.status = 'PUBLISHED'
                ) AS completed_oldest_at,
                COUNT(*) FILTER (WHERE outbox.status = 'DEAD_LETTER') AS isolated_depth,
                MIN(outbox.dead_lettered_at) FILTER (
                    WHERE outbox.status = 'DEAD_LETTER'
                ) AS isolated_oldest_at,
                COUNT(*) FILTER (
                    WHERE outbox.status = 'CLAIMED'
                      AND outbox.lease_expires_at <= :observedAt
                ) + (
                    SELECT COUNT(*)
                    FROM conversation_projection_inbox inbox
                    WHERE inbox.status = 'PROCESSING'
                      AND inbox.lease_expires_at <= :observedAt
                ) AS expired_leases,
                COUNT(*) FILTER (
                    WHERE outbox.status = 'PUBLISHED'
                      AND (
                          NOT EXISTS (
                              SELECT 1
                              FROM conversation_projection_inbox message_receipt
                              WHERE message_receipt.event_id = outbox.event_id
                                AND message_receipt.consumer_name = :messageConsumer
                                AND message_receipt.status = 'COMPLETED'
                          )
                          OR (
                              outbox.event_type = 'ASSISTANT_TURN_COMMITTED_V1'
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM conversation_projection_inbox trajectory_receipt
                                  WHERE trajectory_receipt.event_id = outbox.event_id
                                    AND trajectory_receipt.consumer_name = :trajectoryConsumer
                                    AND trajectory_receipt.status = 'COMPLETED'
                              )
                          )
                      )
                ) AS missing_receipts
            FROM conversation_projection_outbox outbox
            """;

    private final DatabaseClient databaseClient;

    ConversationProjectionQueueProbe(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public DurableQueueName queue() {
        return DurableQueueName.CONVERSATION_PROJECTION;
    }

    @Override
    public Mono<DurableQueueInspection> inspect(Instant observedAt) {
        Instant observation = Objects.requireNonNull(observedAt, "observedAt");
        return databaseClient.sql(INSPECTION_SQL)
                .bind("observedAt", observation)
                .bind("messageConsumer", MessageIndexingListener.CONSUMER_NAME)
                .bind("trajectoryConsumer", TrajectoryListener.CONSUMER_NAME)
                .map((row, metadata) -> aggregate(row))
                .one()
                .map(aggregate -> ConversationProjectionQueueProbeMapper.map(aggregate, observation));
    }

    private static ConversationProjectionQueueProbeMapper.Aggregate aggregate(Row row) {
        return new ConversationProjectionQueueProbeMapper.Aggregate(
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
