package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricThresholdProfile;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

public interface AgentOpsMetricThresholdProfileRepository extends ReactiveCrudRepository<AgentOpsMetricThresholdProfile, UUID> {

    Flux<AgentOpsMetricThresholdProfile> findByMetricId(UUID metricId);

    Mono<Integer> deleteByMetricId(UUID metricId);
}
