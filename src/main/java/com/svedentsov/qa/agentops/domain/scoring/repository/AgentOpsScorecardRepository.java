package com.svedentsov.qa.agentops.domain.scoring.repository;

import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentOpsScorecardRepository extends ReactiveCrudRepository<AgentOpsScorecard, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE model_version_id = :modelVersionId
              AND run_id = :runId
            LIMIT 1
            """)
    Mono<AgentOpsScorecard> findByModelVersionIdAndRunId(
            UUID modelVersionId,
            UUID runId
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE run_id = :runId
            ORDER BY calculated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsScorecard> findLatestByRunId(UUID runId);

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE run_id IS NOT NULL
              AND model_version_id = ANY(:modelVersionIds)
              AND (:projectId IS NULL OR project_id = :projectId)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findRecentWithRunIdForModelVersions(
            UUID projectId,
            UUID[] modelVersionIds,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE run_id IS NOT NULL
              AND (:projectId IS NULL OR project_id = :projectId)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findRecentWithRunId(
            UUID projectId,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE run_id IS NOT NULL
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:excludedScorecardId IS NULL OR id <> :excludedScorecardId)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findRecentComparable(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            UUID excludedScorecardId,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE model_version_id = :modelVersionId
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:periodStart IS NULL OR period_start >= :periodStart)
              AND (:periodEnd IS NULL OR period_end <= :periodEnd)
            ORDER BY calculated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsScorecard> findLatest(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE model_version_id = :modelVersionId
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:agentLevel IS NULL OR agent_level = :agentLevel)
              AND (:periodStart IS NULL OR period_start >= :periodStart)
              AND (:periodEnd IS NULL OR period_end <= :periodEnd)
            ORDER BY calculated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsScorecard> findLatestForAgentLevel(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            String agentLevel,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd
    );

    @Query("""
            SELECT DISTINCT ON (COALESCE(agent_name, ''))
                *
            FROM agentops_scorecards
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:periodStart IS NULL OR period_start >= :periodStart)
              AND (:periodEnd IS NULL OR period_end <= :periodEnd)
              AND agent_name IS NOT NULL
            ORDER BY COALESCE(agent_name, ''), calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findLatestPerAgent(
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:periodStart IS NULL OR period_start >= :periodStart)
              AND (:periodEnd IS NULL OR period_end <= :periodEnd)
              AND agent_name IS NOT NULL
            ORDER BY agent_name ASC, calculated_at ASC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findForTrend(
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_scorecards
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND (:periodStart IS NULL OR period_start >= :periodStart OR calculated_at >= :periodStart)
              AND (:periodEnd IS NULL OR period_end <= :periodEnd OR calculated_at <= :periodEnd)
            ORDER BY calculated_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsScorecard> findRecentForPolicyPreview(
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );
}
