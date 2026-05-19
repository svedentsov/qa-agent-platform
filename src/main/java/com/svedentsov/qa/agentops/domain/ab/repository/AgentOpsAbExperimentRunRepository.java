package com.svedentsov.qa.agentops.domain.ab.repository;

import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRun;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAbExperimentRunRepository extends ReactiveCrudRepository<AgentOpsAbExperimentRun, UUID> {

    @Query("""
            SELECT *
            FROM agentops_ab_experiment_runs
            WHERE experiment_id = :experimentId
            ORDER BY created_at DESC
            LIMIT 1
            """)
    Mono<AgentOpsAbExperimentRun> findLatestByExperimentId(UUID experimentId);

    @Query("""
            SELECT *
            FROM agentops_ab_experiment_runs
            WHERE experiment_id = :experimentId
            ORDER BY created_at DESC
            LIMIT :limit
            """)
    Flux<AgentOpsAbExperimentRun> findRecentByExperimentId(UUID experimentId, int limit);
}
