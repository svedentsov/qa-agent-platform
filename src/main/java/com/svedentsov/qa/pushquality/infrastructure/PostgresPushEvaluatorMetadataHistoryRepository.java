package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorMetadataHistoryPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

@Repository
public class PostgresPushEvaluatorMetadataHistoryRepository implements PushEvaluatorMetadataHistoryPort {
    private final DatabaseClient database;

    public PostgresPushEvaluatorMetadataHistoryRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database);
    }

    @Override
    public Mono<Instant> recordingStartedAt() {
        return database.sql("SELECT started_at FROM push_evaluator_metadata_history_epoch WHERE singleton = TRUE")
            .map((row, ignored) -> Objects.requireNonNull(row.get("started_at", OffsetDateTime.class)).toInstant())
            .one();
    }

    @Override
    public Flux<Change> list(String evaluatorCode, Instant definitionCreatedAt, long beforeRevision, int limit) {
        return database.sql("""
                SELECT history.definition_revision, history.previous_label, history.previous_description,
                       history.label, history.description, history.changed_by, history.changed_at
                  FROM push_evaluator_metadata_history history
                 WHERE history.evaluator_code = :code
                   AND history.definition_created_at = :definitionCreatedAt
                   AND history.definition_revision < :beforeRevision
                 ORDER BY history.definition_revision DESC LIMIT :limit
                """)
            .bind("code", evaluatorCode)
            .bind("definitionCreatedAt", OffsetDateTime.ofInstant(definitionCreatedAt, ZoneOffset.UTC))
            .bind("beforeRevision", beforeRevision).bind("limit", limit)
            .map((row, ignored) -> new Change(
                Objects.requireNonNull(row.get("definition_revision", Long.class)),
                row.get("previous_label", String.class), row.get("previous_description", String.class),
                row.get("label", String.class), row.get("description", String.class),
                row.get("changed_by", String.class),
                Objects.requireNonNull(row.get("changed_at", OffsetDateTime.class)).toInstant()))
            .all();
    }
}
