package com.svedentsov.qa.agentops.domain.scenariogenerator.repository;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsGeneratedScenarioRepository extends ReactiveCrudRepository<AgentOpsGeneratedScenario, UUID> {

    Flux<AgentOpsGeneratedScenario> findByGenerationRunId(UUID generationRunId);

    @Query("""
            SELECT *
            FROM agentops_generated_scenarios
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentId IS NULL OR agent_id = :agentId)
              AND (:generationRunId IS NULL OR generation_run_id = :generationRunId)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsGeneratedScenario> findCatalogBase(UUID projectId, String agentId, UUID generationRunId, int limit);
}
