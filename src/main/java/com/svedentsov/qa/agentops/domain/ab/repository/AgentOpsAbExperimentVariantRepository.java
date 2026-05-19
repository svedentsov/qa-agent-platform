package com.svedentsov.qa.agentops.domain.ab.repository;

import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentVariant;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAbExperimentVariantRepository extends ReactiveCrudRepository<AgentOpsAbExperimentVariant, UUID> {

    @Query("""
            SELECT *
            FROM agentops_ab_experiment_variants
            WHERE experiment_id = :experimentId
            ORDER BY
              CASE role
                WHEN 'BASELINE' THEN 0
                WHEN 'VARIANT' THEN 1
                ELSE 2
              END,
              created_at ASC
            """)
    Flux<AgentOpsAbExperimentVariant> findByExperimentIdOrdered(UUID experimentId);

    Mono<AgentOpsAbExperimentVariant> findByExperimentIdAndRole(UUID experimentId, String role);
}
