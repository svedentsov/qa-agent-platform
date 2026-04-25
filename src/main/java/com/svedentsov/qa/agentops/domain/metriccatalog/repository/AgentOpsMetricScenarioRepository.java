package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricScenario;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsMetricScenarioRepository extends ReactiveCrudRepository<AgentOpsMetricScenario, UUID> {

    Flux<AgentOpsMetricScenario> findByMetricId(UUID metricId);
}
