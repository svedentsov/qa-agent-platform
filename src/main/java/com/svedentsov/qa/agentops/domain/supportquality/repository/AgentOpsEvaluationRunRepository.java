package com.svedentsov.qa.agentops.domain.supportquality.repository;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Mono;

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
}
