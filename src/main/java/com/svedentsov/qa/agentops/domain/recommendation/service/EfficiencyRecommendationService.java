package com.svedentsov.qa.agentops.domain.recommendation.service;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EfficiencyRecommendationService {

    public List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto> buildRecommendations(
            AgentMetricsSummary summary,
            CostMetricsDto currentCost,
            CostMetricsDto compareCost
    ) {
        double costDelta = deltaPercent(currentCost.getTotalCostUsd(), compareCost.getTotalCostUsd());

        CostPerformanceDashboardResponse.EfficiencyRecommendationDto costRecommendation =
                CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                        .title("Оптимизировать модель для дорогих запусков")
                        .description("Перенести часть сценариев на более дешевую модель для снижения расхода токенов.")
                        .type("COST")
                        .estimatedSavingsUsd(currentCost.getTotalCostUsd() * 0.08)
                        .impactPercent(8.0)
                        .build();

        CostPerformanceDashboardResponse.EfficiencyRecommendationDto reliabilityRecommendation =
                CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                        .title("Снизить процент неуспешных запусков")
                        .description("Добавить ретраи и ранние валидации входных данных для проблемных агентов.")
                        .type("RELIABILITY")
                        .estimatedSavingsUsd(currentCost.getAvgCostPerExecution() * Math.max(1, summary.getFailedExecutions() * 0.2))
                        .impactPercent(Math.max(1.0, (100.0 - summary.getSuccessRate()) * 0.4))
                        .build();

        if (costDelta > 0 || summary.getSuccessRate() < 95.0) {
            return List.of(costRecommendation, reliabilityRecommendation);
        }

        return List.of(
                CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                        .title("Сохранить текущую стратегию исполнения")
                        .description("Метрики стабильны, можно продолжить без изменений, контролируя рост токенов.")
                        .type("STABILITY")
                        .estimatedSavingsUsd(0.0)
                        .impactPercent(0.0)
                        .build()
        );
    }

    private double deltaPercent(double current, double previous) {
        if (previous == 0) {
            return 0;
        }
        return ((current - previous) / previous) * 100.0;
    }
}
