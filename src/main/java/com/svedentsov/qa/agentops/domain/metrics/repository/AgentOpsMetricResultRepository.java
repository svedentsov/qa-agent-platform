package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsMetricResultRepository extends ReactiveCrudRepository<AgentOpsMetricResult, UUID> {

    Flux<AgentOpsMetricResult> findByScorecardId(UUID scorecardId);

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsMetricResult> findRecentByMetricCode(String metricCode, int limit);
}
