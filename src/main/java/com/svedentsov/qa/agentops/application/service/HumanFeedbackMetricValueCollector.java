package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(23)
public class HumanFeedbackMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public HumanFeedbackMetricValueCollector(AgentOpsMetricResultRepository metricResultRepository) {
        super(metricResultRepository);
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
