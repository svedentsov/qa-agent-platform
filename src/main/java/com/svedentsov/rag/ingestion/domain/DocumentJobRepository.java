package com.svedentsov.rag.ingestion.domain;

import com.svedentsov.rag.ingestion.domain.model.DocumentJob;
import com.svedentsov.rag.ingestion.domain.model.JobStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface DocumentJobRepository extends ReactiveCrudRepository<DocumentJob, UUID> {

    Flux<DocumentJob> findByStatusOrderByCreatedAt(JobStatus status, Pageable pageable);

    @Query("""
                UPDATE document_jobs
                SET status = 'PROCESSING', updated_at = NOW()
                WHERE id IN (
                    SELECT id
                    FROM document_jobs
                    WHERE status = 'PENDING'
                    ORDER BY created_at ASC
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING *
            """)
    Flux<DocumentJob> claimJobs(@Param("limit") int limit);

    @Modifying
    @Query("UPDATE document_jobs SET status = :status WHERE id IN (:ids)")
    Mono<Integer> updateStatusForIds(@Param("ids") List<UUID> ids, @Param("status") JobStatus status);

    @Query("SELECT j.id FROM document_jobs j WHERE j.status = 'COMPLETED' AND j.updated_at < :threshold")
    Flux<UUID> findCompletedJobsBefore(@Param("threshold") OffsetDateTime threshold);
}
