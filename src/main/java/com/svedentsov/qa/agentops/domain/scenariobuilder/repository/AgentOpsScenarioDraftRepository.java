package com.svedentsov.qa.agentops.domain.scenariobuilder.repository;

import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsScenarioDraft;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsScenarioDraftRepository extends ReactiveCrudRepository<AgentOpsScenarioDraft, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scenario_drafts
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentId IS NULL OR agent_id = :agentId)
              AND (:status IS NULL OR status = :status)
            ORDER BY updated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScenarioDraft> search(UUID projectId, String agentId, String status, int limit);
}
