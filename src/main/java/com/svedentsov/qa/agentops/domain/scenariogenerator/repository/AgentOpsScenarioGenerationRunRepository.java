package com.svedentsov.qa.agentops.domain.scenariogenerator.repository;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioGenerationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioGenerationRunRepository extends ReactiveCrudRepository<AgentOpsScenarioGenerationRun, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scenario_generation_runs
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentId IS NULL OR agent_id = :agentId)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScenarioGenerationRun> findRecent(UUID projectId, String agentId, int limit);
}
