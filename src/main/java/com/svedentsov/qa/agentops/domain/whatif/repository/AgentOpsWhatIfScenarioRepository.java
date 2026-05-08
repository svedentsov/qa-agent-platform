package com.svedentsov.qa.agentops.domain.whatif.repository;

import com.svedentsov.qa.agentops.domain.whatif.entity.AgentOpsWhatIfScenario;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsWhatIfScenarioRepository extends ReactiveCrudRepository<AgentOpsWhatIfScenario, UUID> {

    @Query("""
            SELECT *
            FROM agentops_what_if_scenarios
            WHERE (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:createdBy IS NULL OR created_by = :createdBy)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsWhatIfScenario> search(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String createdBy,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_what_if_scenarios
            WHERE model_version_id = :modelVersionId
              AND project_id IS NOT DISTINCT FROM :projectId
              AND agent_name IS NOT DISTINCT FROM :agentName
              AND lower(name) = lower(:name)
              AND created_by = :createdBy
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsWhatIfScenario> findReusableScenario(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String name,
            String createdBy
    );
}
