package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(21)
public class RagMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public RagMetricValueCollector(AgentOpsMetricResultRepository metricResultRepository) {
        super(metricResultRepository);
    }

    @Override
    public String collectorType() {
        return "rag";
    }

    @Override
    protected List<String> supportedMarkers() {
        return List.of("rag", "retrieval", "embedding", "knowledge");
    }
}
