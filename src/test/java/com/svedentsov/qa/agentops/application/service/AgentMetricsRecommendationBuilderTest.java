package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentMetricsRecommendationBuilderTest {

    private final AgentMetricsRecommendationBuilder builder = new AgentMetricsRecommendationBuilder();

    @Test
    void shouldNotCreateActionsWithoutActualRiskSignals() {
        assertTrue(builder.build(List.of(), List.of()).isEmpty());
    }

    @Test
    void shouldCreateActionsFromRisksAndDeduplicateByMetricAndLevel() {
        List<AgentMetricsDashboardResponse.RecommendedActionDto> actions = builder.build(List.of(
                risk("hard_gate_violations", "L3", "high", "Рост нарушений жестких ограничений"),
                risk("hard_gate_violations", "L3", "high", "Рост нарушений жестких ограничений"),
                risk("p95_latency_sec", "L6", "high", "Рост p95 задержки")
        ), List.of(
                degradingMetric("reliability", "L2")
        ));

        assertEquals(3, actions.size());
        assertEquals("resolve_hard_gate_violations", actions.getFirst().code());
        assertEquals("high", actions.getFirst().priority());
        assertTrue(actions.stream().anyMatch(action -> "analyze_slow_paths".equals(action.code())));
        assertTrue(actions.stream().anyMatch(action -> "investigate_runtime_reliability".equals(action.code())));
    }

    private AgentMetricsDashboardResponse.RiskDto risk(String metricCode, String agentLevel, String severity, String title) {
        return AgentMetricsDashboardResponse.RiskDto.builder()
                .title(title)
                .severity(severity)
                .agentLevel(agentLevel)
                .metricCode(metricCode)
                .currentValue(BigDecimal.ONE)
                .baselineValue(BigDecimal.ZERO)
                .delta(BigDecimal.ONE)
                .build();
    }

    private AgentMetricsDashboardResponse.DegradingMetricDto degradingMetric(String metricCode, String agentLevel) {
        return AgentMetricsDashboardResponse.DegradingMetricDto.builder()
                .metricCode(metricCode)
                .metricName(metricCode)
                .agentLevel(agentLevel)
                .severity("medium")
                .currentValue(BigDecimal.ONE)
                .baselineValue(BigDecimal.TEN)
                .delta(BigDecimal.valueOf(-9))
                .build();
    }
}
