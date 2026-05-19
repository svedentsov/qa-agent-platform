package com.svedentsov.qa.agentops.domain.scenariobuilder.repository;

import com.svedentsov.qa.agentops.domain.scenariobuilder.entity.AgentOpsEvaluationRunStep;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsEvaluationRunStepRepository extends ReactiveCrudRepository<AgentOpsEvaluationRunStep, UUID> {

    Flux<AgentOpsEvaluationRunStep> findByRunIdOrderByStepOrderAsc(UUID runId);

    @Modifying
    @Query("DELETE FROM agentops_evaluation_run_steps WHERE run_id = :runId")
    Mono<Integer> deleteByRunId(UUID runId);
}
