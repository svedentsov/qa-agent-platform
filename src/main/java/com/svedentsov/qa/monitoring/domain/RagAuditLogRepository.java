package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.monitoring.model.RagAuditLog;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Repository
public interface RagAuditLogRepository extends ReactiveCrudRepository<RagAuditLog, UUID> {
    Mono<Boolean> existsByRequestId(String requestId);

    Mono<RagAuditLog> findByRequestId(String requestId);

    Mono<RagAuditLog> findByRequestIdAndProjectId(String requestId, UUID projectId);

    Mono<Boolean> existsByRequestIdAndProjectId(String requestId, UUID projectId);

    Mono<RagAuditLog> findByTaskId(UUID taskId);

    Flux<RagAuditLog> findByTaskIdIn(List<UUID> taskIds);

    @Query("SELECT * FROM rag_audit_log ORDER BY created_at DESC LIMIT 5")
    Flux<RagAuditLog> findTop5ByOrderByCreatedAtDesc();
}
