package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(24)
public class BillingMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public BillingMetricValueCollector(AgentOpsMetricResultRepository metricResultRepository) {
        super(metricResultRepository);
    }

    @Override
    public String collectorType() {
        return "billing";
    }

    @Override
    protected List<String> supportedMarkers() {
        return List.of("billing", "cost", "finops", "usage");
    }
}
