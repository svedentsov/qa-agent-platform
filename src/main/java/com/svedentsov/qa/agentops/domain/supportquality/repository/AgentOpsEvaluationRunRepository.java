package com.svedentsov.qa.agentops.domain.supportquality.repository;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentOpsEvaluationRunRepository extends ReactiveCrudRepository<AgentOpsEvaluationRun, UUID> {

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE (:packageId IS NULL OR package_id = :packageId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:environment IS NULL OR environment = :environment)
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationRun> findLatest(UUID packageId, UUID modelVersionId, UUID projectId, String environment);

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:periodStart IS NULL OR started_at >= :periodStart)
              AND (:periodEnd IS NULL OR started_at <= :periodEnd)
            ORDER BY started_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsEvaluationRun> findForCoverage(
            UUID projectId,
            UUID modelVersionId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE (:packageId IS NULL OR package_id = :packageId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:projectId IS NULL OR project_id = :projectId)
              AND (:environment IS NULL OR environment = :environment)
              AND (:agentName IS NULL OR LOWER(agent_name) LIKE LOWER(CONCAT('%', :agentName, '%')))
              AND (:periodStart IS NULL OR started_at >= :periodStart)
              AND (:periodEnd IS NULL OR started_at <= :periodEnd)
            ORDER BY started_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsEvaluationRun> findForRagEvaluation(
            UUID packageId,
            UUID modelVersionId,
            UUID projectId,
            String environment,
            String agentName,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE (:projectId IS NULL OR project_id = :projectId)
              AND (:modelVersionId IS NULL OR model_version_id = :modelVersionId)
              AND (:environment IS NULL OR environment = :environment)
              AND (:agentName IS NULL OR agent_name = :agentName)
              AND LOWER(status) = 'running'
            ORDER BY started_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationRun> findRunning(
            UUID projectId,
            UUID modelVersionId,
            String environment,
            String agentName
    );

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE scenario_builder_draft_id = :draftId
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationRun> findLatestByScenarioBuilderDraftId(UUID draftId);

    @Query("""
            SELECT *
            FROM agentops_evaluation_runs
            WHERE scenario_builder_draft_id = :draftId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsEvaluationRun> findRecentByScenarioBuilderDraftId(UUID draftId, int limit);
}
