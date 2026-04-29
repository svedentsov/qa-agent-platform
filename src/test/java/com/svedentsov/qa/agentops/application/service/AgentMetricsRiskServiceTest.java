package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentMetricsRiskServiceTest {

    private final AgentMetricsRiskService service = new AgentMetricsRiskService();

    @Test
    void shouldBuildTopRisksAndDegradingMetricsFromWorseningComparisons() {
        AgentMetricsRiskService.RiskResult result = service.analyze(List.of(
                comparison("reliability", "Надежность", "L2", 85, 92, "higher_is_better", "%"),
                comparison("p95_latency_sec", "p95 задержка", "L6", 2.8, 2.0, "lower_is_better", "s"),
                comparison("success_rate", "Успешность", "L3", 97, 91, "higher_is_better", "%")
        ), 5, 5);

        assertEquals(2, result.topRisks().size());
        assertEquals(2, result.degradingMetrics().size());
        assertEquals("p95_latency_sec", result.topRisks().getFirst().metricCode());
        assertEquals("high", result.topRisks().getFirst().severity());
        assertEquals("up", result.degradingMetrics().getFirst().deltaDirection());
    }

    @Test
    void shouldTreatHardGateViolationGrowthAsHighSeverity() {
        AgentMetricsRiskService.RiskResult result = service.analyze(List.of(
                comparison("hard_gate_violations", "Нарушения жестких ограничений", "L3", 1, 0, "lower_is_better", null)
        ), 5, 5);

        AgentMetricsDashboardResponse.RiskDto risk = result.topRisks().getFirst();
        assertEquals("hard_gate_violations", risk.metricCode());
        assertEquals("high", risk.severity());
        assertTrue(risk.title().contains("жестких ограничений"));
    }

    private AgentMetricsRiskService.MetricComparison comparison(
            String metricCode,
            String metricName,
            String agentLevel,
            double current,
            double baseline,
            String direction,
            String unit
    ) {
        return new AgentMetricsRiskService.MetricComparison(
                metricCode,
                metricName,
                "level",
                agentLevel,
                BigDecimal.valueOf(current),
                BigDecimal.valueOf(baseline),
                direction,
                unit
        );
    }
}
