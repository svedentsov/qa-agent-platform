package com.svedentsov.qa.agentops.domain.recommendation.repository;

import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsRecommendationRepository extends ReactiveCrudRepository<AgentOpsRecommendation, UUID> {

    @Query("""
            SELECT *
            FROM agentops_recommendations
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:status IS NULL OR status = :status)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsRecommendation> findRecommendations(UUID projectId, String agentName, String status, int limit);
}
