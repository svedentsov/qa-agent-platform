package com.svedentsov.qa.agentops.domain.whatif.repository;

import com.svedentsov.qa.agentops.domain.whatif.entity.AgentOpsWhatIfScenario;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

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
}
