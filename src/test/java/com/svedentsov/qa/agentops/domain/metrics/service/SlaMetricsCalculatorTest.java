package com.svedentsov.qa.agentops.domain.metrics.service;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SlaMetricsCalculatorTest {

    private final SlaMetricsCalculator calculator = new SlaMetricsCalculator();

    @Test
    void shouldUseFailedExecutionsAsSlaBreaches() {
        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .failedExecutions(27)
                .build();

        assertEquals(27, calculator.calculateSlaBreaches(summary));
    }
}
