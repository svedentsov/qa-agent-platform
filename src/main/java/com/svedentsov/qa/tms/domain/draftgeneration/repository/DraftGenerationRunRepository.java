package com.svedentsov.qa.tms.domain.draftgeneration.repository;

import com.svedentsov.qa.tms.domain.draftgeneration.entity.DraftGenerationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface DraftGenerationRunRepository extends R2dbcRepository<DraftGenerationRun, UUID> {

    Flux<DraftGenerationRun> findAllByProjectIdOrderByStartedAtDesc(UUID projectId);

    Flux<DraftGenerationRun> findAllByProjectIdAndAgentNameOrderByStartedAtDesc(UUID projectId, String agentName);

    @Query("""
            SELECT * FROM draft_generation_runs
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
            ORDER BY started_at DESC
            LIMIT :limit
            """)
    Flux<DraftGenerationRun> findHistory(
            @Param("projectId") UUID projectId,
            @Param("agentName") String agentName,
            @Param("limit") int limit
    );
}
