package com.svedentsov.qa.agentops.domain.runinspector.repository;

import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsRunSignalValueRepository extends ReactiveCrudRepository<AgentOpsRunSignalValue, UUID> {

    Flux<AgentOpsRunSignalValue> findByRunIdOrderByObservedAtAsc(UUID runId);
}
