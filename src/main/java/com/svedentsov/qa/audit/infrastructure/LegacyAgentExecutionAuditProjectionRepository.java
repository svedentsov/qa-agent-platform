package com.svedentsov.qa.audit.infrastructure;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;

@Repository
public class LegacyAgentExecutionAuditProjectionRepository {

    private final DatabaseClient databaseClient;

    public LegacyAgentExecutionAuditProjectionRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Flux<LegacyAgentExecutionAuditProjectionRow> findUnprojected(int limit) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException(
                    "Legacy agent Audit projection limit must be between 1 and 500"
            ));
        }
        // Deliberately do not select input_payload, output_result, summary or error_message.
        return databaseClient.sql("""
                SELECT history.id,
                       history.agent_name,
                       history.execution_id,
                       history.project_id,
                       history.test_case_id,
                       history.status,
                       history.started_at,
                       history.completed_at,
                       history.created_at
                  FROM agent_execution_history history
                 WHERE history.status IN ('SUCCESS', 'FAILURE')
                   AND NOT EXISTS (
                       SELECT 1
                         FROM audit_events projected
                        WHERE projected.source_system = 'legacy-agent-history'
                          AND projected.source_record_type = 'agent_execution_history'
                          AND projected.source_record_id = history.id::text
                          AND projected.source_sequence = 0
                   )
                 ORDER BY COALESCE(history.completed_at, history.started_at, history.created_at), history.id
                 LIMIT :limit
                """)
                .bind("limit", limit)
                .map((row, metadata) -> new LegacyAgentExecutionAuditProjectionRow(
                        row.get("id", java.util.UUID.class),
                        row.get("agent_name", String.class),
                        row.get("execution_id", java.util.UUID.class),
                        row.get("project_id", java.util.UUID.class),
                        row.get("test_case_id", java.util.UUID.class),
                        row.get("status", String.class),
                        instant(row.get("started_at", OffsetDateTime.class)),
                        instant(row.get("completed_at", OffsetDateTime.class)),
                        instant(row.get("created_at", OffsetDateTime.class))
                ))
                .all();
    }

    private static java.time.Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
