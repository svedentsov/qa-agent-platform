package com.svedentsov.qa.agentops.domain.ab.repository;

import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperiment;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAbExperimentRepository extends ReactiveCrudRepository<AgentOpsAbExperiment, UUID> {

    Mono<AgentOpsAbExperiment> findByCode(String code);

    @Query("""
            SELECT *
            FROM agentops_ab_experiments
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:status IS NULL OR LOWER(status) = LOWER(:status))
            ORDER BY updated_at DESC, created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAbExperiment> findForList(UUID projectId, String status, int limit);
}
