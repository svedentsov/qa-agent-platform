package com.svedentsov.qa.agentops.domain.budget.service;

import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class BudgetComplianceService {

    @Value("${app.finops.observability.budget.min-monthly-usd:5000}")
    private double minMonthlyBudgetUsd = 5000.0;

    @Value("${app.finops.observability.budget.min-monthly-tokens:1000000}")
    private long minMonthlyTokenBudget = 1_000_000L;

    @Value("${app.finops.observability.budget.autoscale-multiplier:1.5}")
    private double autoscaleMultiplier = 1.5;

    public CostPerformanceDashboardResponse.BudgetDto buildBudget(CostMetricsDto costMetrics) {
        double usedUsd = costMetrics.getTotalCostUsd();
        double monthlyBudgetUsd = Math.max(usedUsd * autoscaleMultiplier, minMonthlyBudgetUsd);
        long usedTokens = costMetrics.getTotalTokens();
        long monthlyTokenBudget = Math.max((long) (usedTokens * autoscaleMultiplier), minMonthlyTokenBudget);

        return CostPerformanceDashboardResponse.BudgetDto.builder()
                .monthlyBudgetUsd(monthlyBudgetUsd)
                .usedBudgetUsd(usedUsd)
                .usagePercent(monthlyBudgetUsd > 0 ? (usedUsd / monthlyBudgetUsd) * 100 : 0.0)
                .monthlyTokenBudget(monthlyTokenBudget)
                .usedTokens(usedTokens)
                .tokenUsagePercent(monthlyTokenBudget > 0 ? (double) usedTokens / monthlyTokenBudget * 100 : 0.0)
                .build();
    }

    public CostPerformanceDashboardResponse.TokenComplianceDto buildTokenCompliance(
            CostPerformanceDashboardResponse.BudgetDto budget
    ) {
        long overLimit = Math.max(0, budget.usedTokens() - budget.monthlyTokenBudget());
        long inLimit = Math.max(0, budget.usedTokens() - overLimit);
        double inLimitPercent = budget.usedTokens() > 0 ? (double) inLimit / budget.usedTokens() * 100 : 100.0;

        return CostPerformanceDashboardResponse.TokenComplianceDto.builder()
                .inLimitPercent(inLimitPercent)
                .inLimitTokens(inLimit)
                .overLimitTokens(overLimit)
                .build();
    }
}
