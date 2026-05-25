package com.svedentsov.qa.agentops.domain.scenariogenerator.repository;

import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsScenarioGenerationPreset;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioGenerationPresetRepository extends ReactiveCrudRepository<AgentOpsScenarioGenerationPreset, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scenario_generation_presets
            WHERE (:projectId IS NULL OR project_id = :projectId)
            ORDER BY is_default DESC, created_at DESC
            """)
    Flux<AgentOpsScenarioGenerationPreset> findForWorkspace(UUID projectId);
}
