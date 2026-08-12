package com.svedentsov.qa.agentops.api.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CostPerformanceDashboardSchemaContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldMatchContractRequiredFields() throws Exception {
        CostPerformanceDashboardResponse response = CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.parse("2026-04-22T10:00:00Z"))
                        .autoRefreshSeconds(60)
                        .dataFreshness("near-real-time")
                        .build())
                .kpis(List.of())
                .costTrend(List.of())
                .latencyTrend(List.of())
                .semanticUsageTrend(List.of())
                .agentGroupCost(List.of())
                .agentGroupCostTrend(List.of())
                .modelComparison(List.of(
                        CostPerformanceDashboardResponse.ModelComparisonRowDto.builder()
                                .modelName("gpt-4o")
                                .executions(10)
                                .successRate(93.5)
                                .totalCostUsd(12.3)
                                .costPerExecutionUsd(1.23)
                                .totalTokens(1000)
                                .inputTokens(650L)
                                .outputTokens(350L)
                                .avgLatencySec(2.1)
                                .build()
                ))
                .runs(List.of(
                        CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                                .runId("run-1")
                                .startedAt(Instant.parse("2026-04-22T09:55:00Z"))
                                .agentName("Research Agent")
                                .agentLevel("L4")
                                .modelName("gpt-4o")
                                .status("SUCCESS")
                                .durationMs(2310L)
                                .costUsd(0.042)
                                .totalTokens(1560)
                                .inputTokens(980)
                                .outputTokens(580)
                                .retryCount(1)
                                .verdict("ACCEPT")
                                .baselineCostDeltaPercent(12.1)
                                .build()
                ))
                .budget(CostPerformanceDashboardResponse.BudgetDto.builder()
                        .monthlyBudgetUsd(1000)
                        .usedBudgetUsd(100)
                        .usagePercent(10)
                        .monthlyTokenBudget(50000)
                        .usedTokens(1000)
                        .tokenUsagePercent(2)
                        .warningThresholdPercent(85)
                        .criticalThresholdPercent(95)
                        .budgetSource("configured")
                        .build())
                .tokenCompliance(CostPerformanceDashboardResponse.TokenComplianceDto.builder()
                        .inLimitPercent(96)
                        .inLimitTokens(960)
                        .overLimitTokens(40)
                        .build())
                .costAnomalies(List.of())
                .efficiencyRecommendations(List.of())
                .efficiencyIndex(CostPerformanceDashboardResponse.EfficiencyIndexDto.builder()
                        .totalScore(82)
                        .costScore(79)
                        .performanceScore(85)
                        .reliabilityScore(84)
                        .verdict("Good")
                        .build())
                .build();

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsBytes(response));

        assertHas(root, "headerMeta");
        assertHas(root, "kpis");
        assertHas(root, "costTrend");
        assertHas(root, "latencyTrend");
        assertHas(root, "semanticUsageTrend");
        assertHas(root, "agentGroupCost");
        assertHas(root, "agentGroupCostTrend");
        assertHas(root, "modelComparison");
        assertHas(root, "runs");
        assertHas(root, "budget");
        assertHas(root, "tokenCompliance");
        assertHas(root, "costAnomalies");
        assertHas(root, "efficiencyRecommendations");
        assertHas(root, "efficiencyIndex");

        assertHas(root.path("headerMeta"), "generatedAt");
        assertHas(root.path("headerMeta"), "autoRefreshSeconds");
        assertHas(root.path("headerMeta"), "dataFreshness");

        assertHas(root.path("budget"), "monthlyBudgetUsd");
        assertHas(root.path("budget"), "usedBudgetUsd");
        assertHas(root.path("budget"), "usagePercent");
        assertHas(root.path("budget"), "monthlyTokenBudget");
        assertHas(root.path("budget"), "usedTokens");
        assertHas(root.path("budget"), "tokenUsagePercent");
        assertHas(root.path("budget"), "warningThresholdPercent");
        assertHas(root.path("budget"), "criticalThresholdPercent");
        assertHas(root.path("budget"), "budgetSource");

        assertHas(root.path("tokenCompliance"), "inLimitPercent");
        assertHas(root.path("tokenCompliance"), "inLimitTokens");
        assertHas(root.path("tokenCompliance"), "overLimitTokens");

        assertHas(root.path("efficiencyIndex"), "totalScore");
        assertHas(root.path("efficiencyIndex"), "costScore");
        assertHas(root.path("efficiencyIndex"), "performanceScore");
        assertHas(root.path("efficiencyIndex"), "reliabilityScore");
        assertHas(root.path("efficiencyIndex"), "verdict");

        JsonNode modelRow = root.path("modelComparison").get(0);
        assertHas(modelRow, "inputTokens");
        assertHas(modelRow, "outputTokens");

        JsonNode runRow = root.path("runs").get(0);
        assertHas(runRow, "inputTokens");
        assertHas(runRow, "outputTokens");
        assertHas(runRow, "retryCount");
        assertHas(runRow, "verdict");
        assertHas(runRow, "baselineCostDeltaPercent");
    }

    private void assertHas(JsonNode node, String field) {
        assertTrue(node.has(field), "Missing required field: " + field);
        assertTrue(!node.get(field).isNull(), "Field must be non-null: " + field);
    }
}
