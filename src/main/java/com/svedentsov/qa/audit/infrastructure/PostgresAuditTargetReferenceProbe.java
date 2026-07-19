package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.api.AuditTargetReferenceProbe;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

@Repository
public class PostgresAuditTargetReferenceProbe implements AuditTargetReferenceProbe {

    private final DatabaseClient databaseClient;

    public PostgresAuditTargetReferenceProbe(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Mono<Boolean> agentOpsRunExists(UUID runId) {
        return exists("""
                SELECT EXISTS (
                    SELECT 1 FROM agentops_evaluation_runs WHERE id = :id
                ) AS present
                """, runId);
    }

    @Override
    public Mono<Boolean> trajectoryExists(UUID sessionId) {
        return exists("""
                SELECT EXISTS (
                    SELECT 1 FROM agent_runtime_trajectories WHERE session_id = :id
                ) AS present
                """, sessionId);
    }

    private Mono<Boolean> exists(String sql, UUID id) {
        if (id == null) {
            return Mono.just(false);
        }
        return databaseClient.sql(sql)
                .bind("id", Objects.requireNonNull(id, "id"))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("present", Boolean.class)))
                .one()
                .defaultIfEmpty(false)
                .onErrorReturn(false);
    }
}
