package com.svedentsov.qa.knowledge.artifact.repository;

import com.svedentsov.qa.knowledge.artifact.domain.ArtifactDecompositionBatch;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public interface ArtifactDecompositionBatchRepository extends ReactiveCrudRepository<ArtifactDecompositionBatch, UUID> {

    Mono<ArtifactDecompositionBatch> findFirstByIdempotencyKeyOrderByCreatedAtDesc(String idempotencyKey);

    @Query("""
            SELECT * FROM artifact_decomposition_batches
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<ArtifactDecompositionBatch> findRecent(@Param("limit") int limit);

    @Query("""
            SELECT * FROM artifact_decomposition_batches
            WHERE source_page_id = :sourcePageId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<ArtifactDecompositionBatch> findRecentBySourcePageId(
            @Param("sourcePageId") UUID sourcePageId,
            @Param("limit") int limit);

    @Query("""
            SELECT * FROM artifact_decomposition_batches
            WHERE source_page_id = :sourcePageId
              AND id <> :batchId
              AND created_at < :createdAt
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<ArtifactDecompositionBatch> findPreviousBySourcePageId(
            @Param("sourcePageId") UUID sourcePageId,
            @Param("batchId") UUID batchId,
            @Param("createdAt") OffsetDateTime createdAt);

    @Query("""
            SELECT * FROM artifact_decomposition_batches
            WHERE status = 'QUEUED'
            ORDER BY created_at ASC
            LIMIT :limit
            """)
    Flux<ArtifactDecompositionBatch> findQueuedForStageDispatch(@Param("limit") int limit);
}
