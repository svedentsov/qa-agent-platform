package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.RagAuditLog;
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

    Mono<RagAuditLog> findByTaskId(UUID taskId);

    Flux<RagAuditLog> findByTaskIdIn(List<UUID> taskIds);

    @Query("SELECT * FROM rag_audit_log ORDER BY created_at DESC LIMIT 5")
    Flux<RagAuditLog> findTop5ByOrderByCreatedAtDesc();
}
