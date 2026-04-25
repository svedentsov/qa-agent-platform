package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricDefinitionRepository extends ReactiveCrudRepository<AgentOpsMetricDefinition, UUID> {

    Flux<AgentOpsMetricDefinition> findAllByOrderByCodeAsc();

    Flux<AgentOpsMetricDefinition> findByActiveTrueOrderByCodeAsc();

    Flux<AgentOpsMetricDefinition> findByGroupIdOrderByCodeAsc(UUID groupId);

    Flux<AgentOpsMetricDefinition> findByGroupIdAndActiveTrueOrderByCodeAsc(UUID groupId);

    Mono<AgentOpsMetricDefinition> findByCode(String code);
}
