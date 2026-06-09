package com.svedentsov.qa.knowledge.decomposition.repository;

import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.UUID;

@Repository
public interface KnowledgeDecompositionRunRepository extends ReactiveCrudRepository<KnowledgeDecompositionRun, UUID> {

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE file_id = :fileId
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionRun> findLatestByFileId(@Param("fileId") UUID fileId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE source_type = :sourceType
              AND source_id = :sourceId
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionRun> findLatestBySource(
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE source_type = :sourceType
              AND source_id = :sourceId
              AND status = 'COMPLETED'
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionRun> findLatestCompletedBySource(
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE file_id = :fileId
            ORDER BY created_at DESC
            """)
    Flux<KnowledgeDecompositionRun> findByFileIdOrderByCreatedAtDesc(@Param("fileId") UUID fileId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE source_type = :sourceType
              AND source_id = :sourceId
            ORDER BY created_at DESC
            """)
    Flux<KnowledgeDecompositionRun> findBySourceOrderByCreatedAtDesc(
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<KnowledgeDecompositionRun> findRecent(@Param("limit") int limit);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE file_id = :fileId
              AND status IN ('QUEUED', 'RUNNING')
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionRun> findActiveByFileId(@Param("fileId") UUID fileId);

    @Query("""
            SELECT * FROM knowledge_decomposition_runs
            WHERE source_type = :sourceType
              AND source_id = :sourceId
              AND status IN ('QUEUED', 'RUNNING')
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<KnowledgeDecompositionRun> findActiveBySource(
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_runs
            SET status = :status,
                total_fragments = :totalFragments,
                created_count = :createdCount,
                updated_count = :updatedCount,
                skipped_count = :skippedCount,
                error_count = :errorCount,
                error_message = :errorMessage,
                completed_at = CASE
                    WHEN :status IN ('COMPLETED', 'FAILED', 'CANCELLED') THEN NOW()
                    ELSE completed_at
                END,
                updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> updateResult(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("totalFragments") Integer totalFragments,
            @Param("createdCount") Integer createdCount,
            @Param("updatedCount") Integer updatedCount,
            @Param("skippedCount") Integer skippedCount,
            @Param("errorCount") Integer errorCount,
            @Param("errorMessage") String errorMessage);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_runs
            SET quality_status = :qualityStatus,
                quality_score = :qualityScore,
                token_input = :tokenInput,
                token_output = :tokenOutput,
                llm_cost_estimate = :llmCostEstimate,
                updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> updateQuality(
            @Param("id") UUID id,
            @Param("qualityStatus") String qualityStatus,
            @Param("qualityScore") Double qualityScore,
            @Param("tokenInput") Long tokenInput,
            @Param("tokenOutput") Long tokenOutput,
            @Param("llmCostEstimate") BigDecimal llmCostEstimate);

    @Modifying
    @Query("""
            UPDATE knowledge_decomposition_runs
            SET status = 'RUNNING',
                started_at = NOW(),
                updated_at = NOW()
            WHERE id = :id
            """)
    Mono<Integer> markRunning(@Param("id") UUID id);
}
