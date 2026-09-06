package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticHistoryPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorHistoryContracts.DiagnosticSummary;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** No source inputs, execution material, references, oracle or provider payload leaves this query. */
@Repository
public class PostgresPushEvaluatorDiagnosticHistoryRepository implements PushEvaluatorDiagnosticHistoryPort {
    private final DatabaseClient database;
    public PostgresPushEvaluatorDiagnosticHistoryRepository(DatabaseClient database) { this.database = database; }

    @Override public Flux<DiagnosticSummary> list(Query query) {
        StringBuilder sql = new StringBuilder("""
            SELECT job.project_id, job.evaluator_code, job.evaluator_version_id,
                   (job.execution_material #>> '{bindings,0,evaluatorVersion}')::integer AS evaluator_version,
                   job.id AS run_id, job.dataset_id, job.dataset_revision_id, job.dataset_purpose,
                   job.status, COALESCE(run.source_state, 'UNKNOWN') AS source_state,
                   job.parent_run_id, job.attempt, job.item_count,
                   progress.queued, progress.running, progress.completed, progress.failed, progress.cancelled,
                   job.created_at, progress.started_at, job.completed_at
              FROM push_evaluator_test_runs job
              LEFT JOIN push_evaluation_runs run ON run.project_id = job.project_id AND run.id = job.id
              CROSS JOIN LATERAL (
                  SELECT count(*) FILTER (WHERE item.status = 'QUEUED')::integer AS queued,
                         count(*) FILTER (WHERE item.status = 'RUNNING')::integer AS running,
                         count(*) FILTER (WHERE item.status = 'COMPLETED')::integer AS completed,
                         count(*) FILTER (WHERE item.status = 'FAILED')::integer AS failed,
                         count(*) FILTER (WHERE item.status = 'CANCELLED')::integer AS cancelled,
                         min(item.started_at) AS started_at
                    FROM push_evaluator_test_run_items item
                   WHERE item.project_id = job.project_id AND item.run_id = job.id
              ) progress
             WHERE job.project_id = :projectId AND job.evaluator_code = :evaluatorCode
               AND (run.id IS NULL OR run.deleted_at IS NULL)
            """);
        if (query.version() != null) sql.append(" AND (job.execution_material #>> '{bindings,0,evaluatorVersion}')::integer = :version");
        if (query.versionId() != null) sql.append(" AND job.evaluator_version_id = :versionId");
        if (query.status() != null) sql.append(" AND job.status = :status");
        if (query.runId() != null) sql.append(" AND job.id = :runId");
        if (query.from() != null) sql.append(" AND job.created_at >= :fromTime");
        if (query.to() != null) sql.append(" AND job.created_at < :toTime");
        if (query.cursorTime() != null) sql.append(" AND (job.created_at, job.id) < (:cursorTime, :cursorRunId)");
        sql.append(" ORDER BY job.created_at DESC, job.id DESC LIMIT :limit");
        var statement = database.sql(sql.toString()).bind("projectId", query.projectId())
            .bind("evaluatorCode", query.evaluatorCode()).bind("limit", query.limit());
        if (query.version() != null) statement = statement.bind("version", query.version());
        if (query.versionId() != null) statement = statement.bind("versionId", query.versionId());
        if (query.status() != null) statement = statement.bind("status", query.status());
        if (query.runId() != null) statement = statement.bind("runId", query.runId());
        if (query.from() != null) statement = statement.bind("fromTime", query.from().atOffset(ZoneOffset.UTC));
        if (query.to() != null) statement = statement.bind("toTime", query.to().atOffset(ZoneOffset.UTC));
        if (query.cursorTime() != null) statement = statement.bind("cursorTime", query.cursorTime().atOffset(ZoneOffset.UTC)).bind("cursorRunId", query.cursorRunId());
        return statement.map((row, metadata) -> new DiagnosticSummary(
            row.get("project_id", UUID.class), row.get("evaluator_code", String.class), row.get("evaluator_version_id", UUID.class),
            row.get("evaluator_version", Integer.class), row.get("run_id", UUID.class), row.get("dataset_id", UUID.class),
            row.get("dataset_revision_id", UUID.class), row.get("dataset_purpose", String.class), row.get("status", String.class),
            row.get("source_state", String.class), row.get("parent_run_id", UUID.class), row.get("attempt", Integer.class),
            row.get("item_count", Integer.class), row.get("queued", Integer.class), row.get("running", Integer.class),
            row.get("completed", Integer.class), row.get("failed", Integer.class), row.get("cancelled", Integer.class),
            instant(row, "created_at"), instant(row, "started_at"), instant(row, "completed_at"))).all();
    }
    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class); return value == null ? null : value.toInstant();
    }
}
