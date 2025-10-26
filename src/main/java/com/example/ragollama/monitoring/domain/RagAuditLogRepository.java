package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.RagAuditLog;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Реактивный репозиторий для RagAuditLog.
 */
@Repository
public interface RagAuditLogRepository extends ReactiveCrudRepository<RagAuditLog, UUID> {
    /**
     * Проверяет существование записи по requestId.
     *
     * @param requestId ID запроса.
     * @return Mono с булевым значением.
     */
    Mono<Boolean> existsByRequestId(String requestId);

    /**
     * Находит запись по requestId.
     *
     * @param requestId ID запроса.
     * @return Mono с записью.
     */
    Mono<RagAuditLog> findByRequestId(String requestId);

    /**
     * Находит запись по taskId.
     *
     * @param taskId ID задачи.
     * @return Mono с записью.
     */
    Mono<RagAuditLog> findByTaskId(UUID taskId);

    /**
     * Находит все записи аудита для предоставленного списка ID задач.
     *
     * @param taskIds Список идентификаторов задач.
     * @return {@link Flux} с найденными записями аудита.
     */
    Flux<RagAuditLog> findByTaskIdIn(List<UUID> taskIds);

    /**
     * Находит 5 последних записей в журнале аудита.
     *
     * @return Flux с записями.
     */
    @Query("SELECT * FROM rag_audit_log ORDER BY created_at DESC LIMIT 5")
    Flux<RagAuditLog> findTop5ByOrderByCreatedAtDesc();
}
