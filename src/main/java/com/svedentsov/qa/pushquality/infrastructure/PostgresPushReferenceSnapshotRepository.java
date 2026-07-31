package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushReferenceSnapshotPort;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.PublishReferenceSnapshotCommand;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotPayload;
import com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.ReferenceSnapshotSummary;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Instant;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * PostgreSQL-backed immutable reference snapshot store.
 */
@Repository
public class PostgresPushReferenceSnapshotRepository
        implements PushReferenceSnapshotPort {

    private static final Retry UNIQUE_CONFLICT_RETRY = Retry.backoff(
                    32,
                    Duration.ofMillis(2)
            )
            .maxBackoff(Duration.ofMillis(50))
            .filter(DuplicateKeyException.class::isInstance)
            .onRetryExhaustedThrow(
                    (spec, signal) -> signal.failure()
            );

    private static final String COLUMNS = """
            snapshot.id,
            snapshot.project_id,
            snapshot.version,
            snapshot.name,
            snapshot.effective_from,
            snapshot.effective_to,
            snapshot.payload_json,
            snapshot.payload_hash,
            snapshot.created_by,
            snapshot.created_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushReferenceSnapshotRepository(
            DatabaseClient database,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<ReferenceSnapshot> publish(
            PublishReferenceSnapshotCommand command
    ) {
        return database.sql("""
                        WITH project_lock AS MATERIALIZED (
                            SELECT pg_advisory_xact_lock(
                                hashtextextended(
                                    CAST(:projectId AS text),
                                    494
                                )
                            )
                        ),
                        existing AS MATERIALIZED (
                            SELECT stored.*
                              FROM push_reference_snapshots stored
                             CROSS JOIN project_lock
                             WHERE stored.project_id = :projectId
                               AND stored.payload_hash = :payloadHash
                        ),
                        next_version AS MATERIALIZED (
                            SELECT COALESCE(max(stored.version), 0) + 1
                                       AS version
                              FROM push_reference_snapshots stored
                             CROSS JOIN project_lock
                             WHERE stored.project_id = :projectId
                        ),
                        inserted AS (
                            INSERT INTO push_reference_snapshots (
                                id,
                                project_id,
                                version,
                                name,
                                schema_version,
                                effective_from,
                                effective_to,
                                payload_json,
                                payload_hash,
                                created_by,
                                created_at
                            )
                            SELECT :id,
                                   :projectId,
                                   next_version.version,
                                   :name,
                                   :schemaVersion,
                                   :effectiveFrom,
                                   :effectiveTo,
                                   :payloadJson,
                                   :payloadHash,
                                   :createdBy,
                                   :createdAt
                              FROM next_version
                             WHERE NOT EXISTS (SELECT 1 FROM existing)
                            RETURNING *
                        )
                        SELECT *
                          FROM inserted
                        UNION ALL
                        SELECT *
                          FROM existing
                         WHERE NOT EXISTS (SELECT 1 FROM inserted)
                        LIMIT 1
                        """)
                .bind("id", command.snapshotId())
                .bind("projectId", command.projectId())
                .bind("name", command.name())
                .bind(
                        "schemaVersion",
                        command.payload().schemaVersion()
                )
                .bind(
                        "effectiveFrom",
                        timestamp(command.effectiveFrom())
                )
                .bind(
                        "effectiveTo",
                        timestamp(command.effectiveTo())
                )
                .bind("payloadJson", json(command.payload()))
                .bind("payloadHash", command.payloadHash())
                .bind("createdBy", command.actorId())
                .bind("createdAt", timestamp(command.createdAt()))
                .map((row, metadata) -> snapshot(row))
                .one()
                .retryWhen(UNIQUE_CONFLICT_RETRY);
    }

    @Override
    public Mono<ReferenceSnapshot> find(
            UUID projectId,
            UUID snapshotId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_reference_snapshots snapshot
                         WHERE snapshot.project_id = :projectId
                           AND snapshot.id = :snapshotId
                        """.formatted(COLUMNS))
                .bind("projectId", projectId)
                .bind("snapshotId", snapshotId)
                .map((row, metadata) -> snapshot(row))
                .one();
    }

    @Override
    public Flux<ReferenceSnapshotSummary> list(UUID projectId) {
        return database.sql("""
                        SELECT snapshot.id,
                               snapshot.version,
                               snapshot.name,
                               snapshot.effective_from,
                               snapshot.effective_to,
                               snapshot.payload_hash,
                               snapshot.created_at
                          FROM push_reference_snapshots snapshot
                         WHERE snapshot.project_id = :projectId
                         ORDER BY snapshot.version DESC
                         LIMIT 200
                        """)
                .bind("projectId", projectId)
                .map((row, metadata) -> new ReferenceSnapshotSummary(
                        requiredUuid(row, "id"),
                        requiredInt(row, "version"),
                        requiredText(row, "name"),
                        requiredInstant(row, "effective_from"),
                        requiredInstant(row, "effective_to"),
                        requiredText(row, "payload_hash"),
                        requiredInstant(row, "created_at")
                ))
                .all();
    }

    @Override
    public Mono<BoundReferenceSnapshot> findBoundToRun(
            UUID projectId,
            UUID runId
    ) {
        return database.sql("""
                        SELECT %s,
                               run.input_snapshot_json
                                   ->> 'campaignType' AS campaign_type,
                               run.input_snapshot_json
                                   ->> 'campaignContext' AS campaign_context,
                               run.started_at AS run_started_at
                          FROM push_quality_product_runs_v1 run
                          JOIN push_reference_snapshots snapshot
                            ON snapshot.project_id = run.project_id
                           AND snapshot.id = (
                               run.input_snapshot_json
                                   ->> 'referenceSnapshotId'
                           )::uuid
                           AND snapshot.version = (
                               run.input_snapshot_json
                                   ->> 'referenceSnapshotVersion'
                           )::integer
                           AND snapshot.payload_hash = (
                               run.input_snapshot_json
                                   ->> 'referenceSnapshotHash'
                           )
                         WHERE run.project_id = :projectId
                           AND run.id = :runId
                           AND run.started_at IS NOT NULL
                        """.formatted(COLUMNS))
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> new BoundReferenceSnapshot(
                        snapshot(row),
                        requiredText(row, "campaign_type"),
                        nullableText(row, "campaign_context"),
                        requiredInstant(row, "run_started_at")
                ))
                .one();
    }

    private ReferenceSnapshot snapshot(Row row) {
        return new ReferenceSnapshot(
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredInt(row, "version"),
                requiredText(row, "name"),
                requiredInstant(row, "effective_from"),
                requiredInstant(row, "effective_to"),
                payload(row.get("payload_json")),
                requiredText(row, "payload_hash"),
                requiredText(row, "created_by"),
                requiredInstant(row, "created_at")
        );
    }

    private ReferenceSnapshotPayload payload(Object value) {
        try {
            String json = value instanceof Json postgres
                    ? postgres.asString()
                    : String.valueOf(value);
            return objectMapper.readValue(
                    json,
                    ReferenceSnapshotPayload.class
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push reference snapshot is invalid",
                    error
            );
        }
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize Push reference snapshot",
                    error
            );
        }
    }

    private static UUID requiredUuid(Row row, String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static int requiredInt(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(column + " is required");
    }

    private static String requiredText(Row row, String column) {
        String value = nullableText(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static String nullableText(Row row, String column) {
        String value = row.get(column, String.class);
        return value == null || value.isBlank() ? null : value;
    }

    private static Instant requiredInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value != null) {
            return value.toInstant();
        }
        Instant instant = row.get(column, Instant.class);
        if (instant != null) {
            return instant;
        }
        throw new IllegalStateException(column + " is required");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
