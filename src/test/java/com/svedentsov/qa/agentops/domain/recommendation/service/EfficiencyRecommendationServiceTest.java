package com.svedentsov.qa.agentops.domain.recommendation.service;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EfficiencyRecommendationServiceTest {

    private final EfficiencyRecommendationService service = new EfficiencyRecommendationService();

    @Test
    void shouldReturnOptimizationRecommendationsWhenCostGrows() {
        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .failedExecutions(10)
                .successRate(90.0)
                .build();
        CostMetricsDto current = CostMetricsDto.builder()
                .totalCostUsd(1000.0)
                .avgCostPerExecution(2.0)
                .build();
        CostMetricsDto previous = CostMetricsDto.builder()
                .totalCostUsd(800.0)
                .avgCostPerExecution(1.8)
                .build();

        List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto> recommendations =
                service.buildRecommendations(summary, current, previous);

        assertFalse(recommendations.isEmpty());
        assertTrue(recommendations.stream().anyMatch(r -> "COST".equals(r.type())));
    }

    @Test
    void shouldReturnNoRecommendationWhenMetricsAreHealthy() {
        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .totalExecutions(100)
                .successfulExecutions(99)
                .failedExecutions(0)
                .successRate(99.0)
                .build();
        CostMetricsDto current = CostMetricsDto.builder()
                .totalCostUsd(1000.0)
                .avgCostPerExecution(2.0)
                .build();
        CostMetricsDto previous = CostMetricsDto.builder()
                .totalCostUsd(1000.0)
                .avgCostPerExecution(2.0)
                .build();

        List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto> recommendations =
                service.buildRecommendations(summary, current, previous);

        assertTrue(recommendations.isEmpty());
    }
}
