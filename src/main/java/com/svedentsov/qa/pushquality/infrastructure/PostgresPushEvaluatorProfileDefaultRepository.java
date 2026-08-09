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

/** PostgreSQL persistence for immutable evaluator default-selection events. */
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
                        INSERT INTO push_evaluator_profile_default_events (
                            id, project_id, publication_id, selected_by, selected_at
                        ) VALUES (
                            :id, :projectId, :publicationId, :selectedBy, :selectedAt
                        )
                        RETURNING id, project_id, publication_id, selected_by, selected_at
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
