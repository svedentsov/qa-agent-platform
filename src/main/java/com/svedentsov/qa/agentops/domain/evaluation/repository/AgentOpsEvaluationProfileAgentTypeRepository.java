package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationProfileAgentType;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationProfileAgentTypeRepository extends ReactiveCrudRepository<AgentOpsEvaluationProfileAgentType, UUID> {

    Flux<AgentOpsEvaluationProfileAgentType> findByModelIdOrderByAgentTypeAsc(UUID modelId);

    Mono<Void> deleteByModelId(UUID modelId);

    @Query("""
            SELECT *
            FROM agentops_evaluation_profile_agent_types
            WHERE model_id IN (:modelIds)
            ORDER BY agent_type ASC
            """)
    Flux<AgentOpsEvaluationProfileAgentType> findByModelIds(Iterable<UUID> modelIds);
}
