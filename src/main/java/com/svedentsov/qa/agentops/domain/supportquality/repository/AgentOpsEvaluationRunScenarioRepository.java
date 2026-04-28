package com.svedentsov.qa.agentops.domain.supportquality.repository;

import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsEvaluationRunScenarioRepository extends ReactiveCrudRepository<AgentOpsEvaluationRunScenario, UUID> {

    Flux<AgentOpsEvaluationRunScenario> findByRunId(UUID runId);
}
