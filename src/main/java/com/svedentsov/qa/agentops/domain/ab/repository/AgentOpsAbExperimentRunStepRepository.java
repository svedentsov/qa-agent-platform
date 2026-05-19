package com.svedentsov.qa.agentops.domain.ab.repository;

import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentRunStep;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAbExperimentRunStepRepository extends ReactiveCrudRepository<AgentOpsAbExperimentRunStep, UUID> {

    Flux<AgentOpsAbExperimentRunStep> findByAbRunIdOrderByStepOrderAsc(UUID abRunId);

    Mono<AgentOpsAbExperimentRunStep> findByAbRunIdAndStepKey(UUID abRunId, String stepKey);

    @Modifying
    @Query("DELETE FROM agentops_ab_experiment_run_steps WHERE ab_run_id = :abRunId")
    Mono<Integer> deleteByAbRunId(UUID abRunId);
}
