package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsScenarioCoverageMatrixSavedView;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioCoverageMatrixSavedViewRepository extends ReactiveCrudRepository<AgentOpsScenarioCoverageMatrixSavedView, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scenario_coverage_matrix_saved_views
            WHERE owner = :owner OR shared = TRUE
            ORDER BY updated_at DESC NULLS LAST, name ASC
            LIMIT 24
            """)
    Flux<AgentOpsScenarioCoverageMatrixSavedView> findVisibleForOwner(String owner);

    Mono<AgentOpsScenarioCoverageMatrixSavedView> findByOwnerAndName(String owner, String name);
}
