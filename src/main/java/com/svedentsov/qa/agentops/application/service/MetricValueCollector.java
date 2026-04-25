package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import reactor.core.publisher.Mono;

public interface MetricValueCollector {

    String collectorType();

    boolean supports(AgentOpsMetricDefinition metric);

    Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context);
}
