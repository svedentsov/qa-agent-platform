package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL persistence for immutable evaluator default-selection events.
 */
@Repository
public class PostgresPushEvaluatorProfileDefaultRepository
    implements PushEvaluatorProfileDefaultPort {

    private final DatabaseClient database;

    public PostgresPushEvaluatorProfileDefaultRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override
    public Mono<DefaultEvent> append(
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    ) {
        UUID id = UUID.randomUUID();
        return database.sql("""
                WITH authority AS MATERIALIZED (
                    SELECT pg_advisory_xact_lock(
                        hashtextextended(
                            'push-profile-default:' || :projectId,
                            529
                        )
                    )
                ), inserted AS (
                    INSERT INTO push_evaluator_profile_default_events (
                        id, project_id, publication_id,
                        selected_by, selected_at
                    )
                    SELECT :id, :projectId, :publicationId,
                           :selectedBy, :selectedAt
                      FROM authority
                    RETURNING id, project_id, publication_id,
                              selected_by, selected_at
                )
                SELECT id, project_id, publication_id,
                       selected_by, selected_at
                  FROM inserted
                """)
            .bind("id", id)
            .bind("projectId", projectId)
            .bind("publicationId", publicationId)
            .bind("selectedBy", selectedBy.trim())
            .bind("selectedAt", selectedAt.atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> event(row))
            .one();
    }

    @Override
    public Mono<DefaultEvent> appendIfChanged(
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    ) {
        UUID id = UUID.randomUUID();
        return database.sql("""
                WITH authority AS MATERIALIZED (
                    SELECT pg_advisory_xact_lock(
                        hashtextextended(
                            'push-profile-default:' || :projectId,
                            529
                        )
                    )
                ), latest AS MATERIALIZED (
                    SELECT event.id, event.project_id,
                           event.publication_id, event.selected_by,
                           event.selected_at
                      FROM push_evaluator_profile_default_events event
                      CROSS JOIN authority
                     WHERE event.project_id = :projectId
                     ORDER BY event.selected_at DESC, event.id DESC
                     LIMIT 1
                ), inserted AS (
                    INSERT INTO push_evaluator_profile_default_events (
                        id, project_id, publication_id,
                        selected_by, selected_at
                    )
                    SELECT :id, :projectId, :publicationId,
                           :selectedBy, :selectedAt
                      FROM authority
                     WHERE NOT EXISTS (
                         SELECT 1
                           FROM latest
                          WHERE publication_id = :publicationId
                     )
                    RETURNING id, project_id, publication_id,
                              selected_by, selected_at
                )
                SELECT id, project_id, publication_id,
                       selected_by, selected_at
                  FROM inserted
                UNION ALL
                SELECT id, project_id, publication_id,
                       selected_by, selected_at
                  FROM latest
                 WHERE publication_id = :publicationId
                LIMIT 1
                """)
            .bind("id", id)
            .bind("projectId", projectId)
            .bind("publicationId", publicationId)
            .bind("selectedBy", selectedBy.trim())
            .bind("selectedAt", selectedAt.atOffset(ZoneOffset.UTC))
            .map((row, metadata) -> event(row))
            .one();
    }

    @Override
    public Mono<DefaultEvent> findLatest(UUID projectId) {
        return database.sql("""
                SELECT id, project_id, publication_id, selected_by, selected_at
                  FROM push_evaluator_profile_default_events
                 WHERE project_id = :projectId
                 ORDER BY selected_at DESC, id DESC
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .map((row, metadata) -> event(row))
            .one();
    }

    private static DefaultEvent event(Row row) {
        return new DefaultEvent(
            row.get("id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("publication_id", UUID.class),
            row.get("selected_by", String.class),
            row.get("selected_at", OffsetDateTime.class).toInstant()
        );
    }
}
