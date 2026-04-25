package com.svedentsov.qa.agentops.domain.metriccatalog.repository;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDomainLink;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

public interface AgentOpsMetricDomainLinkRepository extends ReactiveCrudRepository<AgentOpsMetricDomainLink, UUID> {

    Flux<AgentOpsMetricDomainLink> findByMetricId(UUID metricId);
}
