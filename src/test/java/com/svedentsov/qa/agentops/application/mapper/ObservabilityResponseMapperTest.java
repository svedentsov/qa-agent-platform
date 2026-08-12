package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import org.junit.jupiter.api.Test;

import java.time.Instant;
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
    void mapCostTrendShouldRespectFiveAndFifteenMinuteBuckets() {
        CostMetricsDto metrics = CostMetricsDto.builder()
                .dailyCosts(List.of(
                        CostMetricsDto.DailyCost.builder()
                                .date(Instant.parse("2026-04-01T10:02:00Z"))
                                .costUsd(1.0)
                                .build(),
                        CostMetricsDto.DailyCost.builder()
                                .date(Instant.parse("2026-04-01T10:06:00Z"))
                                .costUsd(2.0)
                                .build(),
                        CostMetricsDto.DailyCost.builder()
                                .date(Instant.parse("2026-04-01T10:17:00Z"))
                                .costUsd(3.0)
                                .build()
                ))
                .build();

        List<CostPerformanceDashboardResponse.TrendPointDto> fiveMinutes =
                mapper.mapCostTrend(metrics, "5m");
        assertEquals(List.of(
                        Instant.parse("2026-04-01T10:00:00Z"),
                        Instant.parse("2026-04-01T10:05:00Z"),
                        Instant.parse("2026-04-01T10:15:00Z")
                ),
                fiveMinutes.stream()
                        .map(CostPerformanceDashboardResponse.TrendPointDto::timestamp)
                        .toList());

        List<CostPerformanceDashboardResponse.TrendPointDto> fifteenMinutes =
                mapper.mapCostTrend(metrics, "15m");
        assertEquals(2, fifteenMinutes.size());
        assertEquals(3.0, fifteenMinutes.get(0).value());
        assertEquals(3.0, fifteenMinutes.get(1).value());
    }

    @Test
    void buildKpisShouldExposeSecondaryValuesAndCompareDelta() {
        AgentMetricsSummary summary = AgentMetricsSummary.builder()
                .totalExecutions(10)
                .successfulExecutions(9)
                .failedExecutions(1)
                .avgDurationMs(1200.0)
                .successRate(90.0)
                .build();
        CostMetricsDto current = CostMetricsDto.builder()
                .totalCostUsd(12.0)
                .avgCostPerExecution(1.2)
                .executionCount(10)
                .totalTokens(3000)
                .inputTokens(2000)
                .outputTokens(1000)
                .inputCostPer1k(0.001)
                .outputCostPer1k(0.003)
                .build();
        AgentMetricsSummary compareSummary = AgentMetricsSummary.builder()
                .totalExecutions(8)
                .successfulExecutions(7)
                .failedExecutions(1)
                .avgDurationMs(1000.0)
                .successRate(87.5)
                .build();
        CostMetricsDto compare = CostMetricsDto.builder()
                .totalCostUsd(10.0)
                .avgCostPerExecution(1.25)
                .totalTokens(2500)
                .inputTokens(1800)
                .outputTokens(700)
                .build();

        List<CostPerformanceDashboardResponse.KpiCardDto> kpis =
                mapper.buildKpis(summary, current, compareSummary, compare);

        CostPerformanceDashboardResponse.KpiCardDto totalCost = kpis.stream()
                .filter(kpi -> "total_cost".equals(kpi.key()))
                .findFirst()
                .orElseThrow();
        CostPerformanceDashboardResponse.KpiCardDto avgCost = kpis.stream()
                .filter(kpi -> "avg_cost".equals(kpi.key()))
                .findFirst()
                .orElseThrow();

        assertEquals("10 запусков", totalCost.secondaryValue());
        assertEquals("3.0K токенов", avgCost.secondaryValue());
        assertNotNull(totalCost.deltaPercent());
        assertNotNull(avgCost.deltaPercent());
    }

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
    void mapRunsFromReadModelShouldFillVerdictAndBaselineDeltaWithoutInventingTokenSplit() {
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
        assertEquals(200, successRun.totalTokens());
        assertEquals(null, successRun.inputTokens());
        assertEquals(null, successRun.outputTokens());
    }

    @Test
    void mapRunsFromReadModelShouldDeriveTotalTokensFromInputAndOutputWithoutInventingCost() {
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
        assertEquals(null, rows.get(0).costUsd());
    }

    @Test
    void mapModelComparisonShouldLeaveTokenSplitUnknownWhenRunLevelSplitIsMissing() {
        AgentMetricsSummary.ModelMetrics gpt4o = AgentMetricsSummary.ModelMetrics.builder()
                .modelName("gpt-4o")
                .executionCount(1)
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
                        .totalTokens(1000)
                        .startedAt(OffsetDateTime.now())
                        .build()
        );

        List<CostPerformanceDashboardResponse.ModelComparisonRowDto> rows = mapper.mapModelComparison(summary, runs);

        assertEquals(1, rows.size());
        assertEquals(null, rows.get(0).inputTokens());
        assertEquals(null, rows.get(0).outputTokens());
    }
}
