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
}
