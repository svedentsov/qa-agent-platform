package com.svedentsov.qa.agentops.domain.budget.service;

import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class BudgetComplianceService {

    private static final String BUDGET_SOURCE_CONFIGURED = "configured";
    private static final String BUDGET_SOURCE_NOT_CONFIGURED = "not_configured";

    private final double monthlyBudgetUsd;
    private final long monthlyTokenBudget;
    private final double warningThresholdPercent;
    private final double criticalThresholdPercent;

    public BudgetComplianceService(
            @Value("${app.finops.observability.budget.monthly-usd}")
            double monthlyBudgetUsd,
            @Value("${app.finops.observability.budget.monthly-tokens}")
            long monthlyTokenBudget,
            @Value("${app.finops.observability.budget.warning-threshold-percent}")
            double warningThresholdPercent,
            @Value("${app.finops.observability.budget.critical-threshold-percent}")
            double criticalThresholdPercent
    ) {
        this.monthlyBudgetUsd = Math.max(0.0, monthlyBudgetUsd);
        this.monthlyTokenBudget = Math.max(0L, monthlyTokenBudget);
        this.warningThresholdPercent = clampPercent(warningThresholdPercent);
        this.criticalThresholdPercent = Math.max(this.warningThresholdPercent, clampPercent(criticalThresholdPercent));
    }

    public CostPerformanceDashboardResponse.BudgetDto buildBudget(CostMetricsDto costMetrics) {
        double usedUsd = Math.max(0.0, costMetrics.getTotalCostUsd());
        long usedTokens = Math.max(0L, costMetrics.getTotalTokens());

        return CostPerformanceDashboardResponse.BudgetDto.builder()
                .monthlyBudgetUsd(monthlyBudgetUsd)
                .usedBudgetUsd(usedUsd)
                .usagePercent(usagePercent(usedUsd, monthlyBudgetUsd))
                .monthlyTokenBudget(monthlyTokenBudget)
                .usedTokens(usedTokens)
                .tokenUsagePercent(usagePercent(usedTokens, monthlyTokenBudget))
                .warningThresholdPercent(warningThresholdPercent)
                .criticalThresholdPercent(criticalThresholdPercent)
                .budgetSource(isBudgetConfigured() ? BUDGET_SOURCE_CONFIGURED : BUDGET_SOURCE_NOT_CONFIGURED)
                .build();
    }

    public CostPerformanceDashboardResponse.TokenComplianceDto buildTokenCompliance(
            CostPerformanceDashboardResponse.BudgetDto budget
    ) {
        long overLimit = budget.monthlyTokenBudget() > 0
                ? Math.max(0, budget.usedTokens() - budget.monthlyTokenBudget())
                : 0;
        long inLimit = Math.max(0, budget.usedTokens() - overLimit);
        double inLimitPercent = budget.usedTokens() > 0 ? (double) inLimit / budget.usedTokens() * 100 : 100.0;

        return CostPerformanceDashboardResponse.TokenComplianceDto.builder()
                .inLimitPercent(inLimitPercent)
                .inLimitTokens(inLimit)
                .overLimitTokens(overLimit)
                .build();
    }

    private boolean isBudgetConfigured() {
        return monthlyBudgetUsd > 0 || monthlyTokenBudget > 0;
    }

    private static double usagePercent(double used, double budget) {
        return budget > 0 ? (used / budget) * 100 : 0.0;
    }

    private static double clampPercent(double value) {
        return Math.max(0.0, Math.min(100.0, value));
    }
}
