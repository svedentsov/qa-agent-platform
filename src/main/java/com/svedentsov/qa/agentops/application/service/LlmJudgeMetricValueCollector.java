package com.svedentsov.qa.agentops.application.service;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(22)
public class LlmJudgeMetricValueCollector extends ConfiguredSourceMetricValueCollector {

    public LlmJudgeMetricValueCollector(AgentOpsJsonService jsonService) {
        super(jsonService);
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
