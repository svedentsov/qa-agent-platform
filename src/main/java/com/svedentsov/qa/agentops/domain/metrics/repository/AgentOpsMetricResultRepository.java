package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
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

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
              AND raw_value IS NOT NULL
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:periodStart IS NULL OR calculated_at >= :periodStart OR period_end >= :periodStart)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsMetricResult> findDistributionSamples(
            String metricCode,
            UUID modelVersionId,
            UUID projectId,
            OffsetDateTime periodStart,
            int limit
    );

    @Query("""
            SELECT COUNT(*)
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
            """)
    Mono<Long> countByMetricCode(String metricCode);

    @Query("""
            SELECT COUNT(DISTINCT scorecard_id)
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
              AND scorecard_id IS NOT NULL
            """)
    Mono<Long> countDistinctScorecardsByMetricCode(String metricCode);

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
              AND scorecard_id IS NULL
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (
                    :runId IS NULL
                    OR COALESCE(provenance ->> 'runId', provenance ->> 'run_id') = CAST(:runId AS VARCHAR)
              )
              AND (:periodStart IS NULL OR calculated_at >= :periodStart OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR calculated_at <= :periodEnd OR period_start <= :periodEnd)
              AND raw_value IS NOT NULL
            ORDER BY calculated_at DESC
            LIMIT 1
            """)
    Flux<AgentOpsMetricResult> findLatestCollectable(
            String metricCode,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            UUID runId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    );

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = :metricCode
              AND scorecard_id IS NULL
              AND collector_type = ANY(:collectorTypes)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (
                    :runId IS NULL
                    OR COALESCE(provenance ->> 'runId', provenance ->> 'run_id') = CAST(:runId AS VARCHAR)
              )
              AND (:periodStart IS NULL OR calculated_at >= :periodStart OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR calculated_at <= :periodEnd OR period_start <= :periodEnd)
              AND raw_value IS NOT NULL
            ORDER BY calculated_at DESC
            LIMIT 1
            """)
    Flux<AgentOpsMetricResult> findLatestCollectableByCollectorTypes(
            String metricCode,
            String[] collectorTypes,
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            UUID runId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    );

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = ANY(:metricCodes)
              AND agent_name IS NOT NULL
              AND (:periodStart IS NULL OR calculated_at >= :periodStart OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR calculated_at <= :periodEnd OR period_start <= :periodEnd)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsMetricResult> findRecentAgentResultsByMetricCodes(
            String[] metricCodes,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_metric_results
            WHERE metric_code = ANY(:metricCodes)
              AND agent_name IS NOT NULL
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:agentName IS NULL OR LOWER(agent_name) LIKE LOWER(CONCAT('%', :agentName, '%')))
              AND (:periodStart IS NULL OR calculated_at >= :periodStart OR period_end >= :periodStart)
              AND (:periodEnd IS NULL OR calculated_at <= :periodEnd OR period_start <= :periodEnd)
            ORDER BY calculated_at ASC
            LIMIT :limit
            """)
    Flux<AgentOpsMetricResult> findForTrendsDrift(
            String[] metricCodes,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );
}
