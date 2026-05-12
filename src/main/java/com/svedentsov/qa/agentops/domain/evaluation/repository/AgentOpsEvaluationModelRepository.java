package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationModelRepository extends ReactiveCrudRepository<AgentOpsEvaluationModel, UUID> {

    @Query("""
            SELECT *
            FROM agentops_evaluation_models
            WHERE (project_id IS NULL OR project_id = :projectId)
              AND archived_at IS NULL
            ORDER BY updated_at DESC
            """)
    Flux<AgentOpsEvaluationModel> findAvailableForProject(UUID projectId);

    @Query("""
            SELECT *
            FROM agentops_evaluation_models
            WHERE archived_at IS NULL
              AND (:projectId IS NULL OR project_id IS NULL OR project_id = :projectId)
              AND (:domainCode IS NULL OR domain_code = :domainCode)
            ORDER BY is_base_profile DESC, updated_at DESC, name ASC
            """)
    Flux<AgentOpsEvaluationModel> findDomainProfiles(UUID projectId, String domainCode);

    @Query("""
            SELECT *
            FROM agentops_evaluation_models
            WHERE profile_code = :profileCode
              AND archived_at IS NULL
            ORDER BY updated_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsEvaluationModel> findFirstByProfileCode(String profileCode);
}
