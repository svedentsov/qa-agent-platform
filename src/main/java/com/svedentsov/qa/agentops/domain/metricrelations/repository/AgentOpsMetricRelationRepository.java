package com.svedentsov.qa.agentops.domain.metricrelations.repository;

import com.svedentsov.qa.agentops.domain.metricrelations.entity.AgentOpsMetricRelation;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricRelationRepository extends ReactiveCrudRepository<AgentOpsMetricRelation, UUID> {

    @Query("""
            SELECT *
            FROM agentops_metric_relations
            WHERE is_active = TRUE
            ORDER BY critical DESC, strength DESC, relation_type ASC
            """)
    Flux<AgentOpsMetricRelation> findActiveOrdered();

    @Query("""
            SELECT *
            FROM agentops_metric_relations
            WHERE is_active = TRUE
              AND (:relationType IS NULL OR :relationType = 'all' OR relation_type = :relationType)
              AND (:influenceType IS NULL OR :influenceType = 'all' OR influence_type = :influenceType)
              AND (:criticalOnly IS NULL OR :criticalOnly = FALSE OR critical = TRUE)
            ORDER BY critical DESC, strength DESC, relation_type ASC
            """)
    Flux<AgentOpsMetricRelation> findActiveByFilters(
            String relationType,
            String influenceType,
            Boolean criticalOnly
    );

    @Query("""
            SELECT relation.*
            FROM agentops_metric_relations relation
            JOIN agentops_metric_definitions source_metric ON source_metric.id = relation.source_metric_id
            JOIN agentops_metric_definitions target_metric ON target_metric.id = relation.target_metric_id
            WHERE relation.is_active = TRUE
              AND source_metric.code = :sourceMetricCode
              AND target_metric.code = :targetMetricCode
            LIMIT 1
            """)
    Mono<AgentOpsMetricRelation> findActiveByMetricCodes(
            String sourceMetricCode,
            String targetMetricCode
    );
}
