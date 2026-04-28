package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationModelVersionRepository extends ReactiveCrudRepository<AgentOpsEvaluationModelVersion, UUID> {

    Flux<AgentOpsEvaluationModelVersion> findByModelIdOrderByCreatedAtDesc(UUID modelId);

    @Query("""
            SELECT *
            FROM agentops_evaluation_model_versions
            WHERE model_id = :modelId AND status = :status
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationModelVersion> findLatestByModelIdAndStatus(UUID modelId, String status);

    @Query("""
            SELECT versions.*
            FROM agentops_evaluation_model_versions versions
            JOIN agentops_evaluation_models models ON models.id = versions.model_id
            WHERE versions.status = 'published'
              AND models.status = 'active'
              AND (:projectId IS NULL OR models.project_id = :projectId OR models.project_id IS NULL)
            ORDER BY
              CASE WHEN :projectId IS NOT NULL AND models.project_id = :projectId THEN 0 ELSE 1 END,
              COALESCE(versions.published_at, versions.created_at) DESC,
              versions.created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationModelVersion> findDefaultPublished(UUID projectId);

    @Query("""
            SELECT versions.*
            FROM agentops_evaluation_model_versions versions
            JOIN agentops_evaluation_models models ON models.id = versions.model_id
            JOIN agentops_evaluation_model_metric_rules rules
              ON rules.model_version_id = versions.id
             AND rules.is_included = TRUE
            JOIN agentops_metric_definitions metrics ON metrics.id = rules.metric_id
            WHERE versions.status = 'published'
              AND models.status = 'active'
              AND (:projectId IS NULL OR models.project_id = :projectId OR models.project_id IS NULL)
              AND jsonb_exists(metrics.profiles, :profile)
            GROUP BY versions.id, models.project_id
            ORDER BY
              CASE WHEN :projectId IS NOT NULL AND models.project_id = :projectId THEN 0 ELSE 1 END,
              COUNT(metrics.id) DESC,
              COALESCE(versions.published_at, versions.created_at) DESC,
              versions.created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationModelVersion> findDefaultPublishedByMetricProfile(UUID projectId, String profile);
}
