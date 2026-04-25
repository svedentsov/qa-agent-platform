package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsEvaluationModelRepository extends ReactiveCrudRepository<AgentOpsEvaluationModel, UUID> {

    @Query("""
            SELECT *
            FROM agentops_evaluation_models
            WHERE project_id IS NULL OR project_id = :projectId
            ORDER BY updated_at DESC
            """)
    Flux<AgentOpsEvaluationModel> findAvailableForProject(UUID projectId);
}
