package com.svedentsov.qa.agentops.application.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(23)
public class HumanFeedbackMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public HumanFeedbackMetricValueCollector(AgentOpsJsonService jsonService) {
        super(jsonService);
    }

    @Override
    public String collectorType() {
        return "human_feedback";
    }

    @Override
    protected List<String> supportedMarkers() {
        return List.of("human_feedback", "feedback", "review", "rating", "survey");
    }
}
