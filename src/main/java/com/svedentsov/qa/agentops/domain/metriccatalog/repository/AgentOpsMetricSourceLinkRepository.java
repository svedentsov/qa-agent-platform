package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricSourceLink;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricSourceLinkRepository extends ReactiveCrudRepository<AgentOpsMetricSourceLink, UUID> {

    Flux<AgentOpsMetricSourceLink> findByMetricId(UUID metricId);

    Mono<Integer> deleteByMetricId(UUID metricId);

    @Query("""
            SELECT *
            FROM agentops_metric_source_links
            WHERE source_id = ANY(:sourceIds)
            """)
    Flux<AgentOpsMetricSourceLink> findBySourceIds(UUID[] sourceIds);
}
