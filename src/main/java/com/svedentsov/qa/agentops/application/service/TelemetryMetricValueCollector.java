package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(20)
public class TelemetryMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public TelemetryMetricValueCollector(AgentOpsMetricResultRepository metricResultRepository) {
        super(metricResultRepository);
    }

    @Override
    public String collectorType() {
        return "telemetry";
    }

    @Override
    protected List<String> supportedMarkers() {
        return List.of("telemetry", "tracing", "apm", "metrics", "logs");
    }
}
