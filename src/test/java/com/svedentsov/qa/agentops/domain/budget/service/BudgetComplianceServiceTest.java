package com.svedentsov.qa.agentops.domain.budget.service;

import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BudgetComplianceServiceTest {

    private final BudgetComplianceService service = new BudgetComplianceService();

    @Test
    void shouldBuildBudgetWithUsagePercent() {
        CostMetricsDto costMetrics = CostMetricsDto.builder()
                .totalCostUsd(10_000.0)
                .totalTokens(2_000_000L)
                .build();

        CostPerformanceDashboardResponse.BudgetDto budget = service.buildBudget(costMetrics);

        assertEquals(15_000.0, budget.monthlyBudgetUsd());
        assertEquals(10_000.0, budget.usedBudgetUsd());
        assertEquals(66.6666, budget.usagePercent(), 0.01);
        assertEquals(3_000_000L, budget.monthlyTokenBudget());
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
                .build();

        CostPerformanceDashboardResponse.TokenComplianceDto compliance = service.buildTokenCompliance(budget);

        assertEquals(83.3333, compliance.inLimitPercent(), 0.01);
        assertEquals(1_000L, compliance.inLimitTokens());
        assertEquals(200L, compliance.overLimitTokens());
    }
}
