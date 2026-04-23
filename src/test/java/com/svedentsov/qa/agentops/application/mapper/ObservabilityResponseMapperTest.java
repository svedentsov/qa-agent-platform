package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObservabilityResponseMapperTest {

    private final ObservabilityResponseMapper mapper = new ObservabilityResponseMapper();

    @Test
    void buildEfficiencyIndexShouldHandleZeroCompareCostWithoutNpe() {
        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .avgDurationMs(1200.0)
                .successRate(92.0)
                .build();

        CostMetricsDto current = CostMetricsDto.builder()
                .totalCostUsd(150.0)
                .build();

        CostMetricsDto compare = CostMetricsDto.builder()
                .totalCostUsd(0.0)
                .build();

        CostPerformanceDashboardResponse.EfficiencyIndexDto result = mapper.buildEfficiencyIndex(summary, current, compare);

        assertNotNull(result);
        assertTrue(result.totalScore() >= 0 && result.totalScore() <= 100);
    }

    @Test
    void mapModelComparisonShouldUseRunLevelTokenAggregationWhenAvailable() {
        AgentMetricsSummary.ModelMetrics gpt4o = AgentMetricsSummary.ModelMetrics.builder()
                .modelName("gpt-4o")
                .executionCount(10)
                .avgDurationMs(1200.0)
                .totalTokens(1000)
                .totalCostUsd(10.0)
                .build();

        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .modelMetrics(Map.of("gpt-4o", gpt4o))
                .build();

        List<AgentRunReadModel> runs = List.of(
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .modelName("gpt-4o")
                        .inputTokens(120)
                        .outputTokens(80)
                        .startedAt(OffsetDateTime.now())
                        .build(),
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .modelName("gpt-4o")
                        .inputTokens(30)
                        .outputTokens(20)
                        .startedAt(OffsetDateTime.now().minusMinutes(1))
                        .build()
        );

        List<CostPerformanceDashboardResponse.ModelComparisonRowDto> rows = mapper.mapModelComparison(summary, runs);

        assertEquals(1, rows.size());
        assertEquals(150L, rows.get(0).inputTokens());
        assertEquals(100L, rows.get(0).outputTokens());
    }

    @Test
    void mapRunsFromReadModelShouldFillFallbackVerdictAndBaselineDelta() {
        List<AgentRunReadModel> runs = List.of(
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .agentName("Agent A")
                        .status("SUCCESS")
                        .modelName("gpt-4o")
                        .costUsd(3.0)
                        .totalTokens(200)
                        .startedAt(OffsetDateTime.now())
                        .build(),
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .agentName("Agent B")
                        .status("FAILURE")
                        .modelName("gpt-4o")
                        .costUsd(1.0)
                        .totalTokens(100)
                        .startedAt(OffsetDateTime.now().minusMinutes(1))
                        .build()
        );

        List<CostPerformanceDashboardResponse.AgentRunRowDto> rows = mapper.mapRunsFromReadModel(runs, 10);

        assertEquals(2, rows.size());
        CostPerformanceDashboardResponse.AgentRunRowDto successRun = rows.stream()
                .filter(row -> "SUCCESS".equalsIgnoreCase(row.status()))
                .findFirst()
                .orElseThrow();

        assertEquals("ACCEPT", successRun.verdict());
        assertNotNull(successRun.baselineCostDeltaPercent());
        assertNotNull(successRun.inputTokens());
        assertNotNull(successRun.outputTokens());
        assertEquals(successRun.totalTokens(), successRun.inputTokens() + successRun.outputTokens());
    }

    @Test
    void mapRunsFromReadModelShouldDeriveTotalTokensFromInputAndOutputWhenMissing() {
        List<AgentRunReadModel> runs = List.of(
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .agentName("Agent C")
                        .status("SUCCESS")
                        .modelName("gpt-4o")
                        .inputTokens(321)
                        .outputTokens(123)
                        .startedAt(OffsetDateTime.now())
                        .build()
        );

        List<CostPerformanceDashboardResponse.AgentRunRowDto> rows = mapper.mapRunsFromReadModel(runs, 10);

        assertEquals(1, rows.size());
        assertEquals(444, rows.get(0).totalTokens());
        assertNotNull(rows.get(0).costUsd());
        assertTrue(rows.get(0).costUsd() > 0);
    }
}
