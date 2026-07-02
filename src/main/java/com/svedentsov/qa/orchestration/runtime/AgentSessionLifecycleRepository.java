package com.svedentsov.qa.orchestration.runtime;

import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * R2DBC-репозиторий для устойчивого состояния жизненного цикла агентских сессий.
 */
@Repository
public interface AgentSessionLifecycleRepository extends ReactiveCrudRepository<AgentSessionLifecycleRecord, UUID> {

    @Query("""
            SELECT *
            FROM agent_session_lifecycle
            WHERE status IN ('RUNNING', 'RESUME_PENDING', 'SUSPENDED')
            """)
    Flux<AgentSessionLifecycleRecord> findRestartCandidates();

    @Modifying
    @Query("""
            INSERT INTO agent_session_lifecycle (
                session_id,
                active_task_id,
                status,
                resume_reason,
                restart_count,
                clean_shutdown_marker,
                active_process_guard,
                resume_pending,
                updated_at
            )
            VALUES (
                :sessionId,
                :activeTaskId,
                :status,
                :resumeReason,
                :restartCount,
                :cleanShutdownMarker,
                :activeProcessGuard,
                :resumePending,
                :updatedAt
            )
            ON CONFLICT (session_id) DO UPDATE SET
                active_task_id = EXCLUDED.active_task_id,
                status = EXCLUDED.status,
                resume_reason = EXCLUDED.resume_reason,
                restart_count = EXCLUDED.restart_count,
                clean_shutdown_marker = EXCLUDED.clean_shutdown_marker,
                active_process_guard = EXCLUDED.active_process_guard,
                resume_pending = EXCLUDED.resume_pending,
                updated_at = EXCLUDED.updated_at
            """)
    Mono<Integer> upsert(
            @Param("sessionId") UUID sessionId,
            @Param("activeTaskId") UUID activeTaskId,
            @Param("status") String status,
            @Param("resumeReason") String resumeReason,
            @Param("restartCount") int restartCount,
            @Param("cleanShutdownMarker") boolean cleanShutdownMarker,
            @Param("activeProcessGuard") boolean activeProcessGuard,
            @Param("resumePending") boolean resumePending,
            @Param("updatedAt") OffsetDateTime updatedAt
    );

    @Modifying
    @Query("""
            DELETE FROM agent_session_lifecycle
            WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')
              AND updated_at < :cutoff
            """)
    Mono<Integer> deleteTerminalBefore(@Param("cutoff") OffsetDateTime cutoff);
}
