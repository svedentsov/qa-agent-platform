package com.svedentsov.qa.agentops.domain.evaluation.repository;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsModelValidationRun;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsModelValidationRunRepository extends ReactiveCrudRepository<AgentOpsModelValidationRun, UUID> {

    Flux<AgentOpsModelValidationRun> findByModelVersionIdOrderByCreatedAtDesc(UUID modelVersionId);
}
