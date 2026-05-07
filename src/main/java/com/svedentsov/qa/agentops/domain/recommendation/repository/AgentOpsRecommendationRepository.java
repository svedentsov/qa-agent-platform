package com.svedentsov.qa.agentops.domain.recommendation.repository;

import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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

    @Query("""
            SELECT *
            FROM agentops_recommendations
            WHERE source_id = :sourceId
              AND title = :title
              AND status IN ('open', 'in_progress')
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsRecommendation> findOpenBySourceIdAndTitle(UUID sourceId, String title);

    @Query("""
            SELECT *
            FROM agentops_recommendations
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND title = :title
              AND status IN ('open', 'in_progress')
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsRecommendation> findOpenByProjectAgentAndTitle(UUID projectId, String agentName, String title);

    @Query("""
            SELECT *
            FROM agentops_recommendations
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:metricId IS NULL OR metric_id = :metricId)
              AND (:scorecardId IS NULL OR scorecard_id = :scorecardId)
              AND (:status IS NULL OR status = :status)
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsRecommendation> findByMetricContext(UUID projectId, UUID metricId, UUID scorecardId, String status, int limit);
}
