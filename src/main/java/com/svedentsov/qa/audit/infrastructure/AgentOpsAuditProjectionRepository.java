package com.svedentsov.qa.audit.infrastructure;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.Set;

@Repository
public class AgentOpsAuditProjectionRepository {

    public static final Set<String> SUPPORTED_ACTIONS = Set.of(
            "run_requested", "run_started", "run_completed", "run_failed",
            "run_cancelled", "run_timed_out",
            "delegation_started", "delegation_completed", "delegation_failed",
            "approval_requested", "approval_approved", "approval_rejected",
            "side_effect_completed", "side_effect_failed"
    );

    private final DatabaseClient databaseClient;

    public AgentOpsAuditProjectionRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Flux<AgentOpsAuditProjectionRow> findUnprojected(int limit) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException("AgentOps Audit projection limit must be between 1 and 500"));
        }
        return databaseClient.sql("""
                SELECT source_event.id,
                       source_event.project_id,
                       source_event.entity_type,
                       source_event.entity_id,
                       lower(source_event.action) AS action,
                       source_event.created_at
                  FROM agentops_audit_events source_event
                 WHERE lower(source_event.action) IN (
                           'run_requested', 'run_started', 'run_completed', 'run_failed',
                           'run_cancelled', 'run_timed_out',
                           'delegation_started', 'delegation_completed', 'delegation_failed',
                           'approval_requested', 'approval_approved', 'approval_rejected',
                           'side_effect_completed', 'side_effect_failed'
                       )
                   AND source_event.entity_id IS NOT NULL
                   AND NOT EXISTS (
                       SELECT 1 FROM audit_events projected
                        WHERE projected.source_system = 'agentops'
                          AND projected.source_record_type = 'agentops_audit_events'
                          AND projected.source_record_id = source_event.id::text
                          AND projected.source_sequence = 0
                   )
                 ORDER BY source_event.created_at, source_event.id
                 LIMIT :limit
                """)
                .bind("limit", limit)
                .map((row, metadata) -> new AgentOpsAuditProjectionRow(
                        row.get("id", java.util.UUID.class),
                        row.get("project_id", java.util.UUID.class),
                        row.get("entity_type", String.class),
                        row.get("entity_id", java.util.UUID.class),
                        row.get("action", String.class),
                        row.get("created_at", OffsetDateTime.class).toInstant()
                ))
                .all();
    }
}
