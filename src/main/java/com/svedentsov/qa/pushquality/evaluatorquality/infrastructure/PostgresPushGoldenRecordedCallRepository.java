package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceHistoryEntry;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRecordedCallPort;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class PostgresPushGoldenRecordedCallRepository implements PushGoldenRecordedCallPort {
    private static final String SELECT = """
        SELECT c.id,c.golden_dataset_id,c.evaluator_code,c.stage,c.workflow_role,c.attempt,c.outcome_code,
            c.identity_sha256,c.request_created_at,COALESCE(c.result_completed_at,c.request_created_at) AS updated_at,
            EXISTS(SELECT 1 FROM push_quality_golden_recorded_call_responses r WHERE r.call_id=c.id) AS has_response
        FROM push_quality_golden_recorded_calls c WHERE c.project_id=:project
        """;
    private final DatabaseClient database;
    public PostgresPushGoldenRecordedCallRepository(DatabaseClient database) { this.database = database; }

    @Override public Flux<PushGoldenInferenceHistoryEntry> history(UUID project, UUID dataset, int limit,
            PushGoldenInferenceHistoryEntry.Boundary before) {
        var query = database.sql(SELECT + " AND c.golden_dataset_id=:dataset"
            + (before == null ? "" : " AND (c.request_created_at<:beforeTime OR (c.request_created_at=:beforeTime AND c.id>:beforeId))")
            + " ORDER BY c.request_created_at DESC,c.id LIMIT :limit")
            .bind("project", project).bind("dataset", dataset).bind("limit", limit);
        if (before != null) query = query.bind("beforeTime", before.createdAt()).bind("beforeId", before.id());
        return query.map((row, metadata) -> entry(row)).all();
    }
    @Override public Mono<PushGoldenInferenceHistoryEntry> find(UUID project, UUID call) {
        return database.sql(SELECT + " AND c.id=:call").bind("project", project).bind("call", call)
            .map((row, metadata) -> entry(row)).one();
    }
    @Override public Mono<byte[]> response(UUID project, UUID call) {
        return database.sql("""
            SELECT r.body FROM push_quality_golden_recorded_call_responses r
            JOIN push_quality_golden_recorded_calls c ON c.id=r.call_id WHERE c.project_id=:project AND c.id=:call
            """).bind("project", project).bind("call", call).map((row, metadata) -> row.get("body", byte[].class)).one();
    }
    private static PushGoldenInferenceHistoryEntry entry(Row row) {
        String outcome = row.get("outcome_code", String.class);
        String state = "RESULT".equals(outcome) ? "RECORDED" : "OUTCOME_UNKNOWN".equals(outcome) ? "UNKNOWN" : "REJECTED";
        // A digest of runtime configuration is not evidence of actual model/settings values.
        return new PushGoldenInferenceHistoryEntry(row.get("id", UUID.class), row.get("golden_dataset_id", UUID.class),
            row.get("evaluator_code", String.class), null, row.get("stage", String.class), row.get("workflow_role", String.class),
            row.get("attempt", Integer.class), null, state, "RESULT".equals(outcome) ? null : outcome,
            row.get("identity_sha256", String.class), 1L, row.get("request_created_at", OffsetDateTime.class).toInstant(),
            row.get("updated_at", OffsetDateTime.class).toInstant(), PushGoldenInferenceHistoryEntry.Origin.RECORDED_CALL,
            false, Boolean.TRUE.equals(row.get("has_response", Boolean.class)), "EXACT_REQUEST_NOT_RECORDED");
    }
}
