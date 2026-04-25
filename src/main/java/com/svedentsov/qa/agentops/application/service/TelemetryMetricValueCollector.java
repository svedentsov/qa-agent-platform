package com.svedentsov.qa.agentops.application.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(20)
public class TelemetryMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public TelemetryMetricValueCollector(AgentOpsJsonService jsonService) {
        super(jsonService);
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
