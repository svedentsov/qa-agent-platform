package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.shared.task.model.AsyncTask;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface AsyncTaskRepository extends ReactiveCrudRepository<AsyncTask, UUID> {

    /** Explicit-id insert lets admission use taskId as workId before RUNNING is persisted. */
    @Query("""
            INSERT INTO async_tasks (id, session_id, status, created_at, updated_at)
            VALUES (:taskId, :sessionId, :status, NOW(), NOW())
            RETURNING *
            """)
    Mono<AsyncTask> insert(
            @Param("taskId") UUID taskId,
            @Param("sessionId") UUID sessionId,
            @Param("status") TaskStatus status
    );

    @Query("""
            INSERT INTO async_tasks (
                id, session_id, status,
                actor_user_id, authorization_stamp, required_permission,
                resource_scope_type, resource_scope_id, authorization_captured_at,
                created_at, updated_at
            )
            VALUES (
                :taskId, :sessionId, :status,
                :actorUserId, :authorizationStamp, :requiredPermission,
                :resourceScopeType, :resourceScopeId, :authorizationCapturedAt,
                NOW(), NOW()
            )
            RETURNING *
            """)
    Mono<AsyncTask> insertAuthorized(
            @Param("taskId") UUID taskId,
            @Param("sessionId") UUID sessionId,
            @Param("status") TaskStatus status,
            @Param("actorUserId") UUID actorUserId,
            @Param("authorizationStamp") String authorizationStamp,
            @Param("requiredPermission") String requiredPermission,
            @Param("resourceScopeType") String resourceScopeType,
            @Param("resourceScopeId") String resourceScopeId,
            @Param("authorizationCapturedAt") OffsetDateTime authorizationCapturedAt
    );

    @Query("SELECT * FROM async_tasks WHERE session_id = :sessionId AND status = :status ORDER BY created_at ASC LIMIT 1")
    Mono<AsyncTask> findBySessionIdAndStatus(UUID sessionId, TaskStatus status);

    @Query("""
            SELECT *
              FROM async_tasks
             WHERE session_id = :sessionId
               AND status IN ('RUNNING', 'CANCELLATION_REQUESTED', 'PENDING_APPROVAL')
             ORDER BY created_at ASC
             LIMIT 1
            """)
    Mono<AsyncTask> findFirstOpenBySessionId(@Param("sessionId") UUID sessionId);

    @Query("SELECT * FROM async_tasks WHERE status = 'RUNNING'")
    Flux<AsyncTask> findStuckTasks();

    /**
     * Atomically changes a task status only when the persisted status is one of
     * the explicitly allowed source states. Returning the updated row lets the
     * lifecycle service run in-memory side effects only for the winner of a
     * concurrent transition race.
     */
    @Query("""
            UPDATE async_tasks
            SET status = :targetStatus,
                updated_at = NOW()
            WHERE id = :taskId
              AND status = ANY(:allowedSourceStatuses)
              AND status NOT IN ('COMPLETED', 'CONTROLLED_STOP', 'TIMEOUT', 'CANCELLED', 'FAILED')
            RETURNING *
            """)
    Mono<AsyncTask> compareAndSetStatus(
            @Param("taskId") UUID taskId,
            @Param("targetStatus") TaskStatus targetStatus,
            @Param("allowedSourceStatuses") String[] allowedSourceStatuses
    );

    /**
     * Error variant of {@link #compareAndSetStatus(UUID, TaskStatus, String[])}.
     * Kept separate so transitions without an error preserve the existing
     * diagnostic instead of binding a nullable query parameter.
     */
    @Query("""
            UPDATE async_tasks
            SET status = :targetStatus,
                error_message = :errorMessage,
                updated_at = NOW()
            WHERE id = :taskId
              AND status = ANY(:allowedSourceStatuses)
              AND status NOT IN ('COMPLETED', 'CONTROLLED_STOP', 'TIMEOUT', 'CANCELLED', 'FAILED')
            RETURNING *
            """)
    Mono<AsyncTask> compareAndSetStatusWithError(
            @Param("taskId") UUID taskId,
            @Param("targetStatus") TaskStatus targetStatus,
            @Param("errorMessage") String errorMessage,
            @Param("allowedSourceStatuses") String[] allowedSourceStatuses
    );

    /**
     * Completes the exact durable task suspended by an approval gate.  The session
     * coordinate is part of the compare-and-set predicate so a forged/stale task id
     * cannot terminalize a task owned by another chat session.
     */
    @Query("""
            UPDATE async_tasks
            SET status = :targetStatus,
                updated_at = NOW()
            WHERE id = :taskId
              AND session_id = :sessionId
              AND status = 'PENDING_APPROVAL'
            RETURNING *
            """)
    Mono<AsyncTask> compareAndSetApprovalTerminalStatus(
            @Param("taskId") UUID taskId,
            @Param("sessionId") UUID sessionId,
            @Param("targetStatus") TaskStatus targetStatus
    );

    Flux<AsyncTask> findAll(Sort sort);
}
