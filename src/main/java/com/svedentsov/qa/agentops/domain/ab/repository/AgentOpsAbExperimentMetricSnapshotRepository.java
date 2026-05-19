package com.svedentsov.qa.agentops.domain.ab.repository;

import com.svedentsov.qa.agentops.domain.ab.entity.AgentOpsAbExperimentMetricSnapshot;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsAbExperimentMetricSnapshotRepository extends ReactiveCrudRepository<AgentOpsAbExperimentMetricSnapshot, UUID> {

    Flux<AgentOpsAbExperimentMetricSnapshot> findByExperimentIdOrderBySortOrderAsc(UUID experimentId);

    Mono<AgentOpsAbExperimentMetricSnapshot> findByExperimentIdAndMetricCode(UUID experimentId, String metricCode);
}
