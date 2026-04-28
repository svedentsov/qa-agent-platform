package com.svedentsov.qa.agentops.domain.recommendation.service;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
public class EfficiencyRecommendationService {

    public List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto> buildRecommendations(
            AgentMetricsSummary summary,
            CostMetricsDto currentCost,
            CostMetricsDto compareCost
    ) {
        double previousCost = compareCost == null ? 0 : compareCost.getTotalCostUsd();
        double costDelta = deltaPercent(currentCost.getTotalCostUsd(), previousCost);
        List<CostPerformanceDashboardResponse.EfficiencyRecommendationDto> recommendations = new ArrayList<>();

        if (costDelta > 0) {
            recommendations.add(buildCostRecommendation(currentCost, costDelta));
        }
        if (summary.getSuccessRate() < 95.0) {
            recommendations.add(buildReliabilityRecommendation(summary, currentCost));
        }
        if (!recommendations.isEmpty()) {
            return recommendations;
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

    private CostPerformanceDashboardResponse.EfficiencyRecommendationDto buildCostRecommendation(
            CostMetricsDto currentCost,
            double costDelta
    ) {
        CostMetricsDto.AgentCostBreakdown topAgent = currentCost.getCostByAgent() == null
                ? null
                : currentCost.getCostByAgent().stream()
                .max(Comparator.comparingDouble(CostMetricsDto.AgentCostBreakdown::getCostUsd))
                .orElse(null);
        Map.Entry<String, Double> topModel = currentCost.getCostByModel() == null
                ? null
                : currentCost.getCostByModel().entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElse(null);
        double topCost = topAgent == null ? currentCost.getTotalCostUsd() : topAgent.getCostUsd();
        double impactPercent = Math.min(30.0, Math.max(1.0, costDelta));
        String target = topAgent == null || topAgent.getAgentName() == null
                ? "самый дорогой сегмент запусков"
                : "агента " + topAgent.getAgentName();
        String modelPart = topModel == null ? "" : " Основной вклад модели: " + topModel.getKey() + ".";
        return CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                .title("Снизить рост стоимости запусков")
                .description("Проверить " + target + ": стоимость выросла относительно базового периода." + modelPart)
                .type("COST")
                .estimatedSavingsUsd(topCost * impactPercent / 100.0)
                .impactPercent(impactPercent)
                .build();
    }

    private CostPerformanceDashboardResponse.EfficiencyRecommendationDto buildReliabilityRecommendation(
            AgentMetricsSummary summary,
            CostMetricsDto currentCost
    ) {
        double gapToTarget = Math.max(0.0, 95.0 - summary.getSuccessRate());
        double avoidableFailedRuns = Math.min(summary.getFailedExecutions(), Math.ceil(summary.getTotalExecutions() * gapToTarget / 100.0));
        return CostPerformanceDashboardResponse.EfficiencyRecommendationDto.builder()
                .title("Разобрать неуспешные запуски")
                .description("Успешность ниже целевого уровня: " + round(summary.getSuccessRate()) + "%. Приоритетны ошибки последних запусков и входная валидация.")
                .type("RELIABILITY")
                .estimatedSavingsUsd(currentCost.getAvgCostPerExecution() * avoidableFailedRuns)
                .impactPercent(gapToTarget)
                .build();
    }

    private double deltaPercent(double current, double previous) {
        if (previous == 0) {
            return 0;
        }
        return ((current - previous) / previous) * 100.0;
    }

    private double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
