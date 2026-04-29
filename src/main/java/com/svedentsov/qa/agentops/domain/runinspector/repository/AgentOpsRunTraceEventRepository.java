package com.svedentsov.qa.agentops.domain.runinspector.repository;

import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunTraceEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsRunTraceEventRepository extends ReactiveCrudRepository<AgentOpsRunTraceEvent, UUID> {

    Flux<AgentOpsRunTraceEvent> findByRunIdOrderByOffsetMsAscStartedAtAsc(UUID runId);
}
