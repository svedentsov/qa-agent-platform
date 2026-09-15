package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.svedentsov.qa.pushquality.dataset.application.PushGoldenPublicationReadPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresPushGoldenPublicationReadRepository implements PushGoldenPublicationReadPort {
    private final DatabaseClient database;

    public PostgresPushGoldenPublicationReadRepository(DatabaseClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override public Mono<View> find(UUID projectId, UUID datasetId) {
        return database.sql("""
            SELECT g.id, g.project_id, g.evaluator_code, g.status AS dataset_status,
                   g.published_dataset_id, g.published_revision_id,
                   s.id AS publication_id, s.state AS publication_state,
                   s.candidate_dataset_id, s.dataset_revision_id AS candidate_revision_id,
                   s.evaluator_version_id, s.control_dataset_id, s.control_revision_id, s.control_run_id,
                   s.decision, s.failure_code AS publication_failure_code, s.released_revision_id,
                   s.updated_at AS publication_updated_at,
                   c.id AS native_control_id, c.run_id AS preparation_run_id,
                   c.state AS native_control_state, c.required_count,
                   c.dataset_id AS native_dataset_id, c.revision_id AS native_revision_id,
                   c.test_run_id AS native_test_run_id, c.failure_code AS native_failure_code,
                   c.updated_at AS native_updated_at, run.completed_item_count,
                   (SELECT count(*)::integer FROM push_quality_golden_native_control_members m
                     WHERE m.control_id=c.id AND m.item_id IS NOT NULL) AS prepared_count
              FROM push_quality_golden_datasets g
              LEFT JOIN LATERAL (
                  SELECT p.* FROM push_quality_golden_working_successors p
                   WHERE p.project_id=g.project_id AND p.golden_dataset_id=g.id
                   ORDER BY p.created_at DESC, p.id DESC LIMIT 1
              ) s ON TRUE
              LEFT JOIN LATERAL (
                  SELECT n.* FROM push_quality_golden_native_controls n
                   JOIN push_quality_golden_pipeline_runs r ON r.id=n.run_id
                    AND r.project_id=g.project_id AND r.program_id=g.program_id
                   WHERE n.golden_dataset_id=g.id
                     AND (n.id=s.native_control_id OR s.id IS NULL)
                   ORDER BY n.created_at DESC, n.id DESC LIMIT 1
              ) c ON TRUE
              LEFT JOIN push_quality_dataset_test_runs run ON run.id=c.test_run_id
               AND run.project_id=g.project_id AND run.dataset_id=c.dataset_id
               AND run.dataset_revision_id=c.revision_id
             WHERE g.project_id=:project AND g.id=:dataset
            """).bind("project", projectId).bind("dataset", datasetId)
            .map((row, metadata) -> new View(uuid(row,"project_id"),uuid(row,"id"),
                row.get("evaluator_code",String.class),row.get("dataset_status",String.class),
                uuid(row,"published_dataset_id"),uuid(row,"published_revision_id"),
                publication(row),control(row))).one();
    }

    private static Publication publication(Row r) {
        UUID id=uuid(r,"publication_id");
        return id==null ? null : new Publication(id,r.get("publication_state",String.class),
            uuid(r,"candidate_dataset_id"),uuid(r,"candidate_revision_id"),uuid(r,"evaluator_version_id"),
            uuid(r,"control_dataset_id"),uuid(r,"control_revision_id"),uuid(r,"control_run_id"),
            r.get("decision",String.class),r.get("publication_failure_code",String.class),
            uuid(r,"released_revision_id"),instant(r,"publication_updated_at"));
    }

    private static Control control(Row r) {
        UUID id=uuid(r,"native_control_id");
        return id==null ? null : new Control(id,uuid(r,"preparation_run_id"),r.get("native_control_state",String.class),
            r.get("prepared_count",Integer.class),r.get("required_count",Integer.class),
            uuid(r,"native_dataset_id"),uuid(r,"native_revision_id"),uuid(r,"native_test_run_id"),
            r.get("completed_item_count",Integer.class),r.get("native_failure_code",String.class),
            instant(r,"native_updated_at"));
    }

    private static UUID uuid(Row r,String name) { return r.get(name,UUID.class); }
    private static Instant instant(Row r,String name) { return r.get(name,OffsetDateTime.class).toInstant(); }
}
