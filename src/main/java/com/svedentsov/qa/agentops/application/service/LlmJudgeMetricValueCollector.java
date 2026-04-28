package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(22)
public class LlmJudgeMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public LlmJudgeMetricValueCollector(AgentOpsMetricResultRepository metricResultRepository) {
        super(metricResultRepository);
    }

    @Override
    public String collectorType() {
        return "llm_judge";
    }

    @Override
    protected List<String> supportedMarkers() {
        return List.of("llm_judge", "judge", "evaluation", "eval");
    }
}
