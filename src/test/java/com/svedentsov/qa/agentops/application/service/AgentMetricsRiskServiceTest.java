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

    @Test
    void shouldApplyDegradationSeverityThresholdsAndIgnoreNonDegradedMetrics() {
        AgentMetricsRiskService.RiskResult result = service.analyze(List.of(
                comparison("success_rate", "Успешность", "L3", 94, 100, "higher_is_better", "%"),
                comparison("scenario_coverage", "Покрытие сценариев", "L4", 97, 100, "higher_is_better", "%"),
                comparison("failure_count", "Сбои", "L2", 1, 0, "lower_is_better", null),
                comparison("p95_latency_sec", "p95 задержка", "L6", 1.8, 2.0, "lower_is_better", "s"),
                comparison("reliability", "Надежность", "L5", 92, 90, "higher_is_better", "%"),
                new AgentMetricsRiskService.MetricComparison(
                        "safety",
                        "Безопасность",
                        "level",
                        "L5",
                        null,
                        BigDecimal.valueOf(90),
                        "higher_is_better",
                        "%"
                )
        ), 10, 10);

        assertEquals(3, result.degradingMetrics().size());
        assertEquals("failure_count", result.degradingMetrics().get(0).metricCode());
        assertEquals("high", result.degradingMetrics().get(0).severity());
        assertEquals("success_rate", result.degradingMetrics().get(1).metricCode());
        assertEquals("medium", result.degradingMetrics().get(1).severity());
        assertEquals("scenario_coverage", result.degradingMetrics().get(2).metricCode());
        assertEquals("low", result.degradingMetrics().get(2).severity());
        assertTrue(result.degradingMetrics().stream().noneMatch(metric -> "p95_latency_sec".equals(metric.metricCode())));
        assertTrue(result.degradingMetrics().stream().noneMatch(metric -> "reliability".equals(metric.metricCode())));
        assertTrue(result.degradingMetrics().stream().noneMatch(metric -> "safety".equals(metric.metricCode())));
    }

    @Test
    void shouldRespectRiskAndMetricLimitsAfterSeveritySorting() {
        AgentMetricsRiskService.RiskResult result = service.analyze(List.of(
                comparison("scenario_coverage", "Покрытие сценариев", "L4", 97, 100, "higher_is_better", "%"),
                comparison("success_rate", "Успешность", "L3", 80, 100, "higher_is_better", "%"),
                comparison("p95_latency_sec", "p95 задержка", "L6", 2.1, 2.0, "lower_is_better", "s")
        ), 1, 2);

        assertEquals(1, result.topRisks().size());
        assertEquals("success_rate", result.topRisks().getFirst().metricCode());
        assertEquals(2, result.degradingMetrics().size());
        assertEquals("success_rate", result.degradingMetrics().get(0).metricCode());
        assertEquals("p95_latency_sec", result.degradingMetrics().get(1).metricCode());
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
