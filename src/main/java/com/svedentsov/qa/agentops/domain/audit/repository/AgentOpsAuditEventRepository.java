package com.svedentsov.qa.agentops.domain.audit.repository;

import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsAuditEventRepository extends ReactiveCrudRepository<AgentOpsAuditEvent, UUID> {

    @Query("""
            SELECT *
            FROM agentops_audit_events
            WHERE (:entityType IS NULL OR entity_type = :entityType)
              AND (:entityId IS NULL OR entity_id = :entityId)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAuditEvent> findAuditEvents(String entityType, UUID entityId, int limit);
}
