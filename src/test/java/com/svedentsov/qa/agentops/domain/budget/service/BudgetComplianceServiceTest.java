package com.svedentsov.qa.agentops.domain.budget.service;

import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BudgetComplianceServiceTest {

    private final BudgetComplianceService service = new BudgetComplianceService(12_000.0, 2_500_000L, 80.0, 90.0);

    @Test
    void shouldBuildBudgetFromConfiguredLimitsWithUsagePercent() {
        CostMetricsDto costMetrics = CostMetricsDto.builder()
                .totalCostUsd(10_000.0)
                .totalTokens(2_000_000L)
                .build();

        CostPerformanceDashboardResponse.BudgetDto budget = service.buildBudget(costMetrics);

        assertEquals(12_000.0, budget.monthlyBudgetUsd());
        assertEquals(10_000.0, budget.usedBudgetUsd());
        assertEquals(83.3333, budget.usagePercent(), 0.01);
        assertEquals(2_500_000L, budget.monthlyTokenBudget());
        assertEquals(2_000_000L, budget.usedTokens());
        assertEquals(80.0, budget.tokenUsagePercent(), 0.01);
        assertEquals(80.0, budget.warningThresholdPercent(), 0.01);
        assertEquals(90.0, budget.criticalThresholdPercent(), 0.01);
        assertEquals("configured", budget.budgetSource());
    }

    @Test
    void shouldNotAutoScaleBudgetWhenUsageExceedsConfiguredLimits() {
        BudgetComplianceService tightBudgetService = new BudgetComplianceService(100.0, 1_000L, 85.0, 95.0);
        CostMetricsDto costMetrics = CostMetricsDto.builder()
                .totalCostUsd(250.0)
                .totalTokens(1_500L)
                .build();

        CostPerformanceDashboardResponse.BudgetDto budget = tightBudgetService.buildBudget(costMetrics);

        assertEquals(100.0, budget.monthlyBudgetUsd());
        assertEquals(250.0, budget.usagePercent(), 0.01);
        assertEquals(1_000L, budget.monthlyTokenBudget());
        assertEquals(150.0, budget.tokenUsagePercent(), 0.01);
    }

    @Test
    void shouldExposeNotConfiguredBudgetWhenLimitsAreMissing() {
        BudgetComplianceService notConfiguredService = new BudgetComplianceService(0.0, 0L, 85.0, 95.0);
        CostMetricsDto costMetrics = CostMetricsDto.builder()
                .totalCostUsd(250.0)
                .totalTokens(1_500L)
                .build();

        CostPerformanceDashboardResponse.BudgetDto budget = notConfiguredService.buildBudget(costMetrics);

        assertEquals(0.0, budget.monthlyBudgetUsd());
        assertEquals(0.0, budget.usagePercent(), 0.01);
        assertEquals(0L, budget.monthlyTokenBudget());
        assertEquals(0.0, budget.tokenUsagePercent(), 0.01);
        assertEquals("not_configured", budget.budgetSource());
    }

    @Test
    void shouldBuildTokenCompliance() {
        CostPerformanceDashboardResponse.BudgetDto budget = CostPerformanceDashboardResponse.BudgetDto.builder()
                .monthlyBudgetUsd(5_000.0)
                .usedBudgetUsd(4_000.0)
                .usagePercent(80.0)
                .monthlyTokenBudget(1_000L)
                .usedTokens(1_200L)
                .tokenUsagePercent(120.0)
                .warningThresholdPercent(85.0)
                .criticalThresholdPercent(95.0)
                .budgetSource("configured")
                .build();

        CostPerformanceDashboardResponse.TokenComplianceDto compliance = service.buildTokenCompliance(budget);

        assertEquals(83.3333, compliance.inLimitPercent(), 0.01);
        assertEquals(1_000L, compliance.inLimitTokens());
        assertEquals(200L, compliance.overLimitTokens());
    }

    @Test
    void shouldTreatTokensAsTrackedButNotOverLimitWhenTokenBudgetIsNotConfigured() {
        CostPerformanceDashboardResponse.BudgetDto budget = CostPerformanceDashboardResponse.BudgetDto.builder()
                .monthlyBudgetUsd(0.0)
                .usedBudgetUsd(4_000.0)
                .usagePercent(0.0)
                .monthlyTokenBudget(0L)
                .usedTokens(1_200L)
                .tokenUsagePercent(0.0)
                .warningThresholdPercent(85.0)
                .criticalThresholdPercent(95.0)
                .budgetSource("not_configured")
                .build();

        CostPerformanceDashboardResponse.TokenComplianceDto compliance = service.buildTokenCompliance(budget);

        assertEquals(100.0, compliance.inLimitPercent(), 0.01);
        assertEquals(1_200L, compliance.inLimitTokens());
        assertEquals(0L, compliance.overLimitTokens());
    }
}
