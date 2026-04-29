package com.svedentsov.qa.agentops.domain.lineage.repository;

import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsRunLineageEventRepository extends ReactiveCrudRepository<AgentOpsRunLineageEvent, UUID> {

    Flux<AgentOpsRunLineageEvent> findByRunIdOrderByEventTimeAsc(UUID runId);

    Flux<AgentOpsRunLineageEvent> findByScorecardIdOrderByEventTimeAsc(UUID scorecardId);
}
