package com.svedentsov.qa.agentops.domain.scenariolibrary.repository;

import com.svedentsov.qa.agentops.domain.scenariolibrary.entity.AgentOpsScenarioLibrarySavedView;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsScenarioLibrarySavedViewRepository extends ReactiveCrudRepository<AgentOpsScenarioLibrarySavedView, UUID> {

    @Query("""
            SELECT *
            FROM agentops_scenario_library_saved_views
            WHERE owner = :owner OR shared = TRUE
            ORDER BY updated_at DESC NULLS LAST, name ASC
            LIMIT 24
            """)
    Flux<AgentOpsScenarioLibrarySavedView> findVisibleForOwner(String owner);

    Mono<AgentOpsScenarioLibrarySavedView> findByOwnerAndName(String owner, String name);
}
