package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRun;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface ArtifactRunRepository extends ReactiveCrudRepository<ArtifactRun, UUID> {

    @Query("""
            SELECT * FROM artifact_runs
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<ArtifactRun> findRecent(@Param("limit") int limit);

    @Query("""
            SELECT * FROM artifact_runs
            WHERE template_id = :templateId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<ArtifactRun> findRecentByTemplateId(@Param("templateId") UUID templateId, @Param("limit") int limit);

    Mono<ArtifactRun> findFirstByTemplateIdAndIdempotencyKey(UUID templateId, String idempotencyKey);

    @Query("""
            SELECT * FROM artifact_runs
            WHERE status = 'QUEUED'
            ORDER BY created_at ASC
            LIMIT :limit
            """)
    Flux<ArtifactRun> findQueued(@Param("limit") int limit);

    @Query("""
            SELECT * FROM artifact_runs
            WHERE status = 'RUNNING'
              AND COALESCE(updated_at, started_at, created_at, NOW()) <= :staleBefore
            ORDER BY COALESCE(updated_at, started_at, created_at) ASC
            LIMIT :limit
            """)
    Flux<ArtifactRun> findStaleRunning(@Param("staleBefore") OffsetDateTime staleBefore, @Param("limit") int limit);

    @Modifying
    @Query("""
            UPDATE artifact_runs
            SET status = 'RUNNING',
                started_at = NOW(),
                updated_at = NOW()
            WHERE id = :runId
              AND status = 'QUEUED'
            """)
    Mono<Integer> claimQueuedRun(@Param("runId") UUID runId);

    @Modifying
    @Query("""
            UPDATE artifact_runs
            SET status = :status,
                quality_status = :qualityStatus,
                quality_score = :qualityScore,
                token_input = :tokenInput,
                token_output = :tokenOutput,
                completed_at = NOW(),
                updated_at = NOW()
            WHERE id = :runId
              AND status = 'RUNNING'
            """)
    Mono<Integer> completeRunningRun(
            @Param("runId") UUID runId,
            @Param("status") String status,
            @Param("qualityStatus") String qualityStatus,
            @Param("qualityScore") Double qualityScore,
            @Param("tokenInput") Long tokenInput,
            @Param("tokenOutput") Long tokenOutput);

    @Modifying
    @Query("""
            UPDATE artifact_runs
            SET status = 'FAILED',
                quality_status = 'FAIL',
                quality_score = 0,
                error_message = :errorMessage,
                completed_at = NOW(),
                updated_at = NOW()
            WHERE id = :runId
              AND status = 'RUNNING'
              AND COALESCE(updated_at, started_at, created_at, NOW()) <= :staleBefore
            """)
    Mono<Integer> recoverStaleRunningRun(
            @Param("runId") UUID runId,
            @Param("staleBefore") OffsetDateTime staleBefore,
            @Param("errorMessage") String errorMessage);
}
