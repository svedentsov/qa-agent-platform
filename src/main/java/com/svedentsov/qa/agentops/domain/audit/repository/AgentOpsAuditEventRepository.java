package com.svedentsov.qa.agentops.domain.audit.repository;

import com.svedentsov.qa.agentops.domain.audit.entity.AgentOpsAuditEvent;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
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

    @Query("""
            SELECT *
            FROM agentops_audit_events
            WHERE entity_type = 'evidence_link'
              AND (:runId IS NULL OR details ->> 'runId' = CAST(:runId AS TEXT))
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAuditEvent> findEvidenceLinkReviewEvents(UUID runId, int limit);

    @Query("""
            SELECT *
            FROM agentops_audit_events
            WHERE (:projectId IS NULL OR project_id = :projectId OR project_id IS NULL)
              AND (
                    (:domainId IS NOT NULL AND entity_type = 'evaluation_domain' AND entity_id = :domainId)
                 OR LOWER(details ->> 'domainCode') = LOWER(:domainCode)
                 OR LOWER(details ->> 'domain_code') = LOWER(:domainCode)
                 OR LOWER(details ->> 'domain') = LOWER(:domainCode)
              )
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAuditEvent> findDomainAuditEvents(UUID projectId, UUID domainId, String domainCode, int limit);

    @Query("""
            SELECT *
            FROM agentops_audit_events
            WHERE (:projectId IS NULL OR project_id = :projectId OR project_id IS NULL)
              AND (:periodStart IS NULL OR created_at >= :periodStart)
              AND (:periodEnd IS NULL OR created_at <= :periodEnd)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAuditEvent> findRecentProjectEvents(
            UUID projectId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );
}
