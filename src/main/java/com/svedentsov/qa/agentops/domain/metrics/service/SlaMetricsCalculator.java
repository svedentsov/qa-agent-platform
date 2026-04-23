package com.svedentsov.qa.agentops.domain.metrics.service;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import org.springframework.stereotype.Service;

@Service
public class SlaMetricsCalculator {

    public long calculateSlaBreaches(AgentMetricsSummary summary) {
        // В первой итерации считаем нарушения SLA как failed executions.
        return summary.getFailedExecutions();
    }
}
