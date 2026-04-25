package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricGroupRepository extends ReactiveCrudRepository<AgentOpsMetricGroup, UUID> {

    Flux<AgentOpsMetricGroup> findAllByOrderBySortOrderAsc();

    Mono<AgentOpsMetricGroup> findByCode(String code);
}
