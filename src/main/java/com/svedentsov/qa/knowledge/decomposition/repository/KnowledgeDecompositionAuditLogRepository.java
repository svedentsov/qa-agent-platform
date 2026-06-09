package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionAuditLog;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface KnowledgeDecompositionAuditLogRepository extends ReactiveCrudRepository<KnowledgeDecompositionAuditLog, UUID> {

    @Query("""
            SELECT * FROM knowledge_decomposition_audit_logs
            WHERE run_id = :runId
            ORDER BY created_at ASC
            """)
    Flux<KnowledgeDecompositionAuditLog> findByRunIdOrderByCreatedAtAsc(@Param("runId") UUID runId);

}
