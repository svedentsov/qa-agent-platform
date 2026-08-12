package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agent.dashboard.domain.AgentMetricsService;
import com.svedentsov.qa.agent.dashboard.domain.AlertService;
import com.svedentsov.qa.agent.dashboard.domain.AnomalyDetectionService;
import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.AlertDto;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.mapper.ObservabilityResponseMapper;
import com.svedentsov.qa.agentops.application.query.CostPerformanceQueryValidator;
import com.svedentsov.qa.agentops.domain.budget.service.BudgetComplianceService;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.service.SlaMetricsCalculator;
import com.svedentsov.qa.agentops.domain.recommendation.service.EfficiencyRecommendationService;
import com.svedentsov.qa.shared.metrics.MetricService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ObservabilityDashboardServiceFallbackTest {

    @Mock
    private AgentMetricsService agentMetricsService;
    @Mock
    private AlertService alertService;
    @Mock
    private AnomalyDetectionService anomalyDetectionService;
    @Mock
    private AgentExecutionHistoryService executionHistoryService;
    @Mock
    private ObservabilitySnapshotService snapshotService;
    @Mock
    private AgentOpsRunReadModelRepository runReadModelRepository;
    @Mock
    private AgentRegistryService agentRegistryService;

    private ObservabilityDashboardService service;

    @BeforeEach
    void setUp() {
        service = new ObservabilityDashboardService(
                agentMetricsService,
                alertService,
                anomalyDetectionService,
                executionHistoryService,
                new ObservabilityResponseMapper(),
                new CostPerformanceQueryValidator(),
                new BudgetComplianceService(5_000.0, 1_000_000L, 85.0, 95.0),
                new EfficiencyRecommendationService(),
                new SlaMetricsCalculator(),
                snapshotService,
                new MetricService(new SimpleMeterRegistry()),
                runReadModelRepository,
                agentRegistryService,
                null
        );
    }

    @Test
    void shouldBuildNonEmptyWidgetsFromRunsWhenCostAndSummaryAreEmpty() {
        when(snapshotService.findActual(any())).thenReturn(Mono.empty());
        when(snapshotService.save(any(), any(), anyInt())).thenReturn(Mono.empty());

        when(agentMetricsService.getMetricsSummary(any(), any(), any()))
                .thenReturn(Mono.just(AgentMetricsSummary.builder().build()));
        when(agentMetricsService.getCostMetrics(any(), any()))
                .thenReturn(Mono.just(CostMetricsDto.builder().build()));
        when(agentMetricsService.getActiveExecutions()).thenReturn(List.of());

        when(executionHistoryService.getExecutionsBetween(any(), any(), anyInt())).thenReturn(Flux.empty());
        when(alertService.getAlerts(any(), any(), any(), anyInt()))
                .thenReturn(Mono.just(new AlertDto.AlertListResponse(List.of(), 0, 0, 0, 0)));
        when(anomalyDetectionService.checkAllAgentsForAnomalies(any())).thenReturn(Mono.just(List.of()));
        when(agentRegistryService.getDefinitionMap()).thenReturn(Map.of());

        List<AgentRunReadModel> runs = List.of(
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .agentName("test-draft")
                        .agentLevel("L2")
                        .status("SUCCESS")
                        .startedAt(OffsetDateTime.parse("2026-04-23T10:00:00Z"))
                        .modelName("gpt-oss:20b")
                        .costUsd(0.012)
                        .inputTokens(3000)
                        .outputTokens(1000)
                        .durationMs(1200L)
                        .build(),
                AgentRunReadModel.builder()
                        .id(UUID.randomUUID())
                        .agentName("test-detail")
                        .agentLevel("L3")
                        .status("SUCCESS")
                        .startedAt(OffsetDateTime.parse("2026-04-23T11:00:00Z"))
                        .modelName("gpt-4.1")
                        .costUsd(0.024)
                        .inputTokens(6000)
                        .outputTokens(1500)
                        .durationMs(1500L)
                        .build()
        );
        when(runReadModelRepository.findRuns(any(), any(), any(), anyInt())).thenReturn(Flux.fromIterable(runs));

        CostPerformanceQuery query = CostPerformanceQuery.builder()
                .start(Instant.parse("2026-04-22T00:00:00Z"))
                .end(Instant.parse("2026-04-24T00:00:00Z"))
                .granularity("hour")
                .build();

        CostPerformanceDashboardResponse response = service.getCostPerformanceDashboard(query).block();

        assertTrue(response.kpis().stream().anyMatch(k -> "total_tokens".equals(k.key()) && k.value() > 0));
        assertFalse(response.costTrend().isEmpty());
        assertTrue(response.costTrend().stream()
                .anyMatch(point -> Instant.parse("2026-04-23T10:00:00Z").equals(point.timestamp())));
        assertTrue(response.costTrend().stream()
                .anyMatch(point -> Instant.parse("2026-04-23T11:00:00Z").equals(point.timestamp())));
        assertFalse(response.agentGroupCost().isEmpty());
        assertFalse(response.agentGroupCostTrend().isEmpty());
        assertFalse(response.modelComparison().isEmpty());
    }

    @Test
    void shouldEstimateLocalModelCostFromConfiguredInputAndOutputRates() {
        double cost = ObservabilityDashboardService.estimatedLlmCostUsd(
                21_092,
                2_520,
                0.001,
                0.003
        );

        assertEquals(0.028652, cost, 0.000000001);
    }

    @Test
    void shouldNotReuseSystemCostAsProjectCostBase() {
        CostMetricsDto systemCost = CostMetricsDto.builder()
                .totalCostUsd(42.0)
                .totalTokens(99_000)
                .build();

        assertSame(
                systemCost,
                ObservabilityDashboardService.projectCostBase(systemCost, null)
        );

        CostMetricsDto projectCost = ObservabilityDashboardService.projectCostBase(
                systemCost,
                UUID.randomUUID()
        );
        assertEquals(0.0, projectCost.getTotalCostUsd());
        assertEquals(0L, projectCost.getTotalTokens());
    }

    @Test
    void shouldNotReuseGenericSystemCostForPushQualityScope() {
        CostMetricsDto systemCost = CostMetricsDto.builder()
                .totalCostUsd(42.0)
                .totalTokens(99_000)
                .build();

        CostMetricsDto pushQualityCost = ObservabilityDashboardService.projectCostBase(
                systemCost,
                null,
                "push-quality"
        );

        assertEquals(0.0, pushQualityCost.getTotalCostUsd());
        assertEquals(0L, pushQualityCost.getTotalTokens());
    }

    @Test
    void shouldBuildSafeSubHourSqlBuckets() {
        assertEquals(
                "date_bin(INTERVAL '5 minutes', started_at, "
                        + "TIMESTAMPTZ '2001-01-01 00:00:00+00')",
                ObservabilityDashboardService.sqlBucketExpression(
                        "started_at",
                        "5m"
                )
        );
        assertEquals(
                "date_bin(INTERVAL '15 minutes', created_at, "
                        + "TIMESTAMPTZ '2001-01-01 00:00:00+00')",
                ObservabilityDashboardService.sqlBucketExpression(
                        "created_at",
                        "15m"
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> ObservabilityDashboardService.sqlBucketExpression(
                        "unsafe_column",
                        "5m"
                )
        );
    }
}
