package com.svedentsov.qa.agentops.domain.metrics.repository;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

public interface AgentOpsRunReadModelRepository {

    Flux<AgentRunReadModel> findRuns(Instant start, Instant end, UUID projectId, int limit);

    Mono<AgentRunReadModel> findRunById(UUID runId, UUID projectId);
}
