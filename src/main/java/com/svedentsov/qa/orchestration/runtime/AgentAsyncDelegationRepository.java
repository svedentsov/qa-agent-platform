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
 * Устойчивый репозиторий для состояния аудита и восстановления фоновых дочерних делегаций.
 */
@Repository
public interface AgentAsyncDelegationRepository extends ReactiveCrudRepository<AgentAsyncDelegationRecord, UUID> {

    @Query("""
        SELECT
            handle_id, parent_execution_id, child_execution_id, session_id, target,
            subtask_preview, status, result_summary_preview, failure_reason,
            created_at, updated_at,
            context_packet_json::text AS context_packet_json,
            context_packet_digest, context_packet_key_id,
            context_packet_expires_at, context_packet_schema_version
        FROM agent_async_delegations
        WHERE status = 'RUNNING'
          AND delegation_key IS NULL
        """)
    Flux<AgentAsyncDelegationRecord> findRunningRestartCandidates();

    @Modifying
    @Query("""
        INSERT INTO agent_async_delegations (
            handle_id,
            parent_execution_id,
            child_execution_id,
            session_id,
            target,
            subtask_preview,
            status,
            result_summary_preview,
            failure_reason,
            created_at,
            updated_at
        )
        VALUES (
            :handleId,
            :parentExecutionId,
            :childExecutionId,
            :sessionId,
            :target,
            :subtaskPreview,
            :status,
            :resultSummaryPreview,
            :failureReason,
            :createdAt,
            :updatedAt
        )
        ON CONFLICT (handle_id) DO UPDATE SET
            parent_execution_id = EXCLUDED.parent_execution_id,
            child_execution_id = EXCLUDED.child_execution_id,
            session_id = EXCLUDED.session_id,
            target = EXCLUDED.target,
            subtask_preview = EXCLUDED.subtask_preview,
            status = EXCLUDED.status,
            result_summary_preview = EXCLUDED.result_summary_preview,
            failure_reason = EXCLUDED.failure_reason,
            updated_at = EXCLUDED.updated_at
        """)
    Mono<Integer> upsert(
        @Param("handleId") UUID handleId,
        @Param("parentExecutionId") UUID parentExecutionId,
        @Param("childExecutionId") UUID childExecutionId,
        @Param("sessionId") UUID sessionId,
        @Param("target") String target,
        @Param("subtaskPreview") String subtaskPreview,
        @Param("status") String status,
        @Param("resultSummaryPreview") String resultSummaryPreview,
        @Param("failureReason") String failureReason,
        @Param("createdAt") OffsetDateTime createdAt,
        @Param("updatedAt") OffsetDateTime updatedAt
    );

    @Modifying
    @Query("""
        INSERT INTO agent_async_delegations (
            handle_id, parent_execution_id, child_execution_id, session_id, target,
            subtask_preview, status, result_summary_preview, failure_reason,
            created_at, updated_at, context_packet_json, context_packet_digest,
            context_packet_key_id, context_packet_expires_at, context_packet_schema_version
        ) VALUES (
            :handleId, :parentExecutionId, :childExecutionId, :sessionId, :target,
            :subtaskPreview, :status, :resultSummaryPreview, :failureReason,
            :createdAt, :updatedAt, CAST(:contextPacketJson AS jsonb), :contextPacketDigest,
            :contextPacketKeyId, :contextPacketExpiresAt, :contextPacketSchemaVersion
        )
        ON CONFLICT (handle_id) DO UPDATE SET
            subtask_preview = EXCLUDED.subtask_preview,
            status = EXCLUDED.status,
            result_summary_preview = EXCLUDED.result_summary_preview,
            failure_reason = EXCLUDED.failure_reason,
            updated_at = EXCLUDED.updated_at
        """)
    Mono<Integer> upsertWithContextPacket(
        @Param("handleId") UUID handleId,
        @Param("parentExecutionId") UUID parentExecutionId,
        @Param("childExecutionId") UUID childExecutionId,
        @Param("sessionId") UUID sessionId,
        @Param("target") String target,
        @Param("subtaskPreview") String subtaskPreview,
        @Param("status") String status,
        @Param("resultSummaryPreview") String resultSummaryPreview,
        @Param("failureReason") String failureReason,
        @Param("createdAt") OffsetDateTime createdAt,
        @Param("updatedAt") OffsetDateTime updatedAt,
        @Param("contextPacketJson") String contextPacketJson,
        @Param("contextPacketDigest") String contextPacketDigest,
        @Param("contextPacketKeyId") String contextPacketKeyId,
        @Param("contextPacketExpiresAt") OffsetDateTime contextPacketExpiresAt,
        @Param("contextPacketSchemaVersion") String contextPacketSchemaVersion
    );

    @Modifying
    @Query("""
        DELETE FROM agent_async_delegations
        WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED', 'REJECTED')
          AND updated_at < :cutoff
        """)
    Mono<Integer> deleteTerminalBefore(@Param("cutoff") OffsetDateTime cutoff);
}
